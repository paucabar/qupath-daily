/**
 * Spot detector: finds small bright spots in one channel (e.g. lipid droplets stained with BODIPY,
 * puncta, vesicles) and adds them as detections of class spotClassName ("Spot" by default).
 * Works on any 2D image with a pixel size and named channels; large images are processed in tiles.
 *
 * Method: multi-scale Laplacian of Gaussian (LoG) blob detection, like TrackMate's LoG detector or
 * skimage blob_log, done with ImageJ 1 (bundled with QuPath; TrackMate is not):
 *   - the channel is read at full resolution in tiles (with an overlap so no spot is cut)
 *   - for each scale sigma, response = sigma^2 x (-Laplacian of the Gaussian-blurred image); the
 *     sigma^2 makes scales comparable, and each pixel keeps its best scale. A bright blob of radius
 *     r answers most strongly at sigma = r / sqrt(2)
 *   - noise differs a lot between scales (the finest scale sees single-pixel shot noise), so each
 *     scale's response is divided by its own noise SD (robust SD, estimated once per parent from
 *     sample tiles). Spots = ImageJ Find Maxima (MaximumFinder) on the best of these
 *     signal-to-noise maps, prominence = kNoise; the size comes from the best unscaled response
 *   - BIG THINGS (bright structures larger than maxDiameterMicrons, e.g. saturated blobs) are
 *     rejected without an intensity threshold: a maximum is dropped if the response at a scale
 *     beyond the spot range is stronger than its best spot-scale response.
 *     Optional extra: bigBlobThreshold > 0 also masks every bright region (raw > threshold) wider
 *     than a spot, plus a margin, so spots on the rims of big blobs are dropped too
 *   - optional intensity filter: minIntensity / maxIntensity > 0 keep only spots whose raw value at
 *     the centre (same channel) is within the range
 * Where it runs: the selected annotations if any; otherwise the annotations of targetClassName;
 * if none match, the whole image.
 * Output:
 *   - spot detections (class spotClassName), circles of the estimated diameter, with "Diameter µm",
 *     "Area µm²" (from the scale, an estimate, not a segmentation), "Peak <channel>" (raw value at
 *     the centre), "LoG response" and "SNR"
 *   - parent (or image root): "Spots", "Spots per mm²", noise SD per scale used
 * Re-running replaces every spotClassName detection whose centre is inside the region (also ones
 * left at the image root by an earlier whole-image run); nothing else is touched.
 * Spots are added as children of the parent annotation. To count them per cell or per fibre later,
 * run Objects > Annotations > Resolve hierarchy (slow with many objects) or count by ROI.
 *
 * The threshold is relative to each image's own noise. Images of one exposure set have similar
 * noise; compare the printed noise SDs if counts between images look off.
 *
 * Requires QuPath 0.7.0 (uses the bundled ImageJ 1; no extension needed). Tested headless with
 * QuPath 0.7.0 on stitched 40x widefield sections (OME-Zarr, 0.158 µm/px).
 */

import groovy.transform.CompileStatic
import ij.plugin.filter.GaussianBlur
import ij.plugin.filter.MaximumFinder
import ij.plugin.filter.RankFilters
import ij.process.ByteProcessor
import ij.process.FloatProcessor
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import qupath.lib.objects.PathObject
import qupath.lib.objects.PathObjects
import qupath.lib.regions.ImagePlane
import qupath.lib.regions.RegionRequest
import qupath.lib.roi.ROIs

// ── Configuration ────────────────────────────────────────────────────────────
// Where to run: selected annotations if any; otherwise the annotations of targetClassName.
// If none match, the whole image.
def targetClassName          = ""        // class name, null (all), or "" (unclassified)
def spotClassName            = "Spot"    // class given to the detected spots

def channelName              = "AF488"   // channel to detect spots in (as named in Brightness & Contrast)

double minDiameterMicrons    = 0.7       // smallest spot diameter (0.7 µm = ~4.4 px at 0.158 µm/px)
double maxDiameterMicrons    = 2.0       // largest spot; 3 µm² = 1.95 µm across
int    nScales               = 6         // scales between min and max (geometric)

double kNoise                = 5.0       // a spot must stand kNoise noise SDs above its surroundings

// Intensity filter on each spot's raw value at its centre ("Peak <channel>"), same channel as above.
// 0 = off. The printed raw p50/p99/p99.9 per region help to pick values.
double minIntensity          = 0         // keep spots with peak >= this
double maxIntensity          = 0         // keep spots with peak <= this

double bigBlobThreshold      = 0         // > 0: also mask bright regions (raw > this) wider than a spot
double bigBlobMarginMicrons  = 1.0       // margin added around those regions

int tileSize                 = 2048      // px at full resolution, before overlap
int nThreads                 = Math.max(1, Runtime.getRuntime().availableProcessors() - 1)
int nNoiseTiles              = 16        // sample tiles for the noise estimate
// ─────────────────────────────────────────────────────────────────────────────

def imageData = getCurrentImageData()
def server    = imageData.getServer()
def hierarchy = imageData.getHierarchy()
def name      = server.getMetadata().getName()
def cal       = server.getPixelCalibration()
if (!cal.hasPixelSizeMicrons()) {
    println "STOP ${name}: no pixel size (set it in Image > Pixel size, or use an image with OME metadata)"
    return
}
double pixelSize = cal.getAveragedPixelSizeMicrons()

def channelNames = server.getMetadata().getChannels().collect { it.getName() }
int ch = channelNames.indexOf(channelName)
if (ch < 0) {
    println "STOP ${name}: no channel '${channelName}' (channels: ${channelNames})"
    return
}

// Scales: sigma = radius / sqrt(2); one extra "big" scale at twice the largest spot radius
double rMinPx = minDiameterMicrons / 2 / pixelSize
double rMaxPx = maxDiameterMicrons / 2 / pixelSize
double[] sigmas = new double[nScales]
for (int i = 0; i < nScales; i++) {
    double f = nScales == 1 ? 0 : i / (double) (nScales - 1)
    sigmas[i] = rMinPx * Math.pow(rMaxPx / rMinPx, f) / Math.sqrt(2)
}
double sigmaBig = 2 * sigmas[nScales - 1]
int pad = (int) Math.ceil(3 * sigmaBig) + 2
double bigOpenRadius   = rMaxPx + 1
double bigMarginRadius = bigOpenRadius + bigBlobMarginMicrons / pixelSize

println "${name}: ${channelName}, ${String.format('%.3f', pixelSize)} µm/px, spot diameter " +
        "${minDiameterMicrons}-${maxDiameterMicrons} µm, sigmas ${sigmas.collect { String.format('%.2f', it) }} px, big ${String.format('%.2f', sigmaBig)} px"

// ── Parents ──────────────────────────────────────────────────────────────────
List<PathObject> parents = getSelectedObjects().findAll { it.isAnnotation() } as List<PathObject>
if (parents.isEmpty()) {
    if (targetClassName == null)
        parents = getAnnotationObjects() as List<PathObject>
    else if (targetClassName == "")
        parents = getAnnotationObjects().findAll { it.getPathClass() == null } as List<PathObject>
    else
        parents = getAnnotationObjects().findAll { it.getPathClass() == getPathClass(targetClassName) } as List<PathObject>
}
if (parents.isEmpty()) {
    println "No region annotations found -- running on the whole image"
    parents = [null]
}
println "Running on: " + parents.collect { it == null ? "whole image" : (it.getName() ?: it.getPathClass()?.toString() ?: "unclassified annotation") }

def spotClass = getPathClass(spotClassName)
def plane = ImagePlane.getDefaultPlane()

for (PathObject parent in parents) {
    def roi = parent?.getROI()
    int x0 = roi ? (int) Math.floor(roi.getBoundsX()) : 0
    int y0 = roi ? (int) Math.floor(roi.getBoundsY()) : 0
    int x1 = roi ? Math.min(server.getWidth(),  (int) Math.ceil(roi.getBoundsX() + roi.getBoundsWidth()))  : server.getWidth()
    int y1 = roi ? Math.min(server.getHeight(), (int) Math.ceil(roi.getBoundsY() + roi.getBoundsHeight())) : server.getHeight()
    def label = parent ? (parent.getName() ?: parent.getPathClass()?.toString() ?: "unclassified annotation") : "whole image"

    // Tiles (core rectangles); skip those that don't touch the parent ROI
    def tiles = []
    for (int ty = y0; ty < y1; ty += tileSize)
        for (int tx = x0; tx < x1; tx += tileSize) {
            int tw = Math.min(tileSize, x1 - tx), th = Math.min(tileSize, y1 - ty)
            if (roi && !roi.getGeometry().intersects(ROIs.createRectangleROI(tx, ty, tw, th, plane).getGeometry()))
                continue
            tiles << [tx, ty, tw, th]
        }

    // Reads a core tile plus overlap; returns [raw, w, h, ox, oy]
    def readTile = { List t ->
        int ox = Math.max(0, (int) t[0] - pad), oy = Math.max(0, (int) t[1] - pad)
        int ex = Math.min(server.getWidth(),  (int) t[0] + (int) t[2] + pad)
        int ey = Math.min(server.getHeight(), (int) t[1] + (int) t[3] + pad)
        int w = ex - ox, h = ey - oy
        def img = server.readRegion(RegionRequest.createInstance(server.getPath(), 1.0, ox, oy, w, h, plane.getZ(), plane.getT()))
        float[] raw = img.getRaster().getSamples(0, 0, w, h, ch, (float[]) null)
        [raw, w, h, ox, oy]
    }

    // Noise: robust SD of each scale's response over sample tiles (median over tiles)
    def sample = tiles.size() <= nNoiseTiles ? tiles :
            (0..<nNoiseTiles).collect { tiles[(int) (it * tiles.size() / nNoiseTiles)] }
    def sds = []
    def rawPct = []
    sample.each { t ->
        def (raw, w, h) = readTile(t)
        sds << (LoG.response((float[]) raw, (int) w, (int) h, sigmas, sigmaBig, null)[0] as List)
        rawPct << (LoG.percentiles((float[]) raw, 7, [50d, 99d, 99.9d] as double[]) as List)
    }
    double[] noise = sds.transpose().collect { it.sort()[(int) (it.size() / 2)] } as double[]
    def p = rawPct.transpose().collect { it.sort()[(int) (it.size() / 2)] }
    println "${label}: noise SD per scale ${noise.collect { String.format('%.3g', it) }}, threshold ${kNoise} x noise; " +
            "raw ${channelName} p50/p99/p99.9 ${p.collect { String.format('%.0f', it) }} (for min/maxIntensity, bigBlobThreshold)"

    // Detect, in parallel over tiles
    def found = new ConcurrentLinkedQueue<PathObject>()
    def done = new AtomicInteger()
    def nRejectedBig = new AtomicInteger()
    def nRejectedIntensity = new AtomicInteger()
    def pool = Executors.newFixedThreadPool(nThreads)
    def futures = tiles.collect { t ->
        pool.submit({
            def (raw, w, h, ox, oy) = readTile(t)
            float[] rawA = (float[]) raw
            def r = LoG.response(rawA, (int) w, (int) h, sigmas, sigmaBig, noise)
            float[] snr = (float[]) r[0]; float[] best = (float[]) r[1]; byte[] scale = (byte[]) r[2]; float[] big = (float[]) r[3]
            byte[] mask = bigBlobThreshold > 0 ?
                    LoG.bigMask(rawA, (int) w, (int) h, (float) bigBlobThreshold, bigOpenRadius, bigMarginRadius) : null
            def pts = new MaximumFinder().getMaxima(new FloatProcessor((int) w, (int) h, snr), kNoise, true, false)
            for (int i = 0; i < pts.npoints; i++) {
                int px = pts.xpoints[i], py = pts.ypoints[i]
                int fx = px + (int) ox, fy = py + (int) oy
                // keep only maxima in the core tile (each spot once), inside the parent
                if (fx < (int) t[0] || fy < (int) t[1] || fx >= (int) t[0] + (int) t[2] || fy >= (int) t[1] + (int) t[3])
                    continue
                if (roi && !roi.contains(fx + 0.5, fy + 0.5))
                    continue
                int idx = py * (int) w + px
                if (snr[idx] < kNoise)
                    continue
                if (big[idx] > best[idx] || (mask != null && mask[idx] != 0)) {
                    nRejectedBig.incrementAndGet()
                    continue
                }
                if ((minIntensity > 0 && rawA[idx] < minIntensity) || (maxIntensity > 0 && rawA[idx] > maxIntensity)) {
                    nRejectedIntensity.incrementAndGet()
                    continue
                }
                double rad = sigmas[scale[idx]] * Math.sqrt(2)
                def det = PathObjects.createDetectionObject(
                        ROIs.createEllipseROI(fx + 0.5 - rad, fy + 0.5 - rad, 2 * rad, 2 * rad, plane), spotClass)
                def ml = det.getMeasurementList()
                ml.put("Diameter µm", 2 * rad * pixelSize)
                ml.put("Area µm²", Math.PI * rad * rad * pixelSize * pixelSize)
                ml.put("Peak ${channelName}".toString(), rawA[idx])
                ml.put("LoG response", best[idx])
                ml.put("SNR", snr[idx])
                found.add(det)
            }
            int n = done.incrementAndGet()
            if (n % Math.max(1, (int) (tiles.size() / 10)) == 0 || n == tiles.size())
                println "  ${label}: ${n}/${tiles.size()} tiles, ${found.size()} spots"
        } as Runnable)
    }
    try {
        futures.each { it.get() }
    } finally {
        pool.shutdown()
    }

    // Replace previous spots in this region: any spotClassName whose centre is inside it, wherever
    // it sits in the hierarchy (e.g. left at the image root by an earlier whole-image run)
    def old = getDetectionObjects().findAll { det ->
        det.getPathClass() == spotClass &&
                (roi == null || roi.contains(det.getROI().getCentroidX(), det.getROI().getCentroidY()))
    }
    if (old) hierarchy.removeObjects(old, true)
    def dets = new ArrayList<PathObject>(found)
    if (parent) {
        parent.addChildObjects(dets)
        hierarchy.fireHierarchyChangedEvent(parent)
    } else {
        hierarchy.addObjects(dets)
    }

    double areaMm2 = (roi ? roi.getArea() : (double) server.getWidth() * server.getHeight()) * pixelSize * pixelSize / 1e6
    def target = parent ?: hierarchy.getRootObject()
    def ml = target.getMeasurementList()
    ml.put("Spots", dets.size())
    ml.put("Spots per mm²", dets.size() / areaMm2)
    for (int i = 0; i < nScales; i++)
        ml.put("Spot noise SD, ${String.format('%.2f', 2 * Math.sqrt(2) * sigmas[i] * pixelSize)} µm".toString(), noise[i])
    println "${label}: ${dets.size()} spots (${String.format('%.0f', dets.size() / areaMm2)} per mm²), " +
            "${nRejectedBig.get()} maxima rejected as big structures, " +
            "${nRejectedIntensity.get()} outside intensity ${minIntensity > 0 ? minIntensity : '-'}..${maxIntensity > 0 ? maxIntensity : '-'}, " +
            "replaced ${old.size()} old"
}
fireHierarchyUpdate()
println "Done ${name}"

// ── Pixel loops ──────────────────────────────────────────────────────────────
@CompileStatic
class LoG {
    static float[] blur(float[] px, int w, int h, double sigma) {
        def fp = new FloatProcessor(w, h, (float[]) px.clone())
        new GaussianBlur().blurGaussian(fp, sigma, sigma, 0.002)
        return (float[]) fp.getPixels()
    }

    // sigma^2 x (-Laplacian): positive on bright blobs
    static float[] negLaplacian(float[] g, int w, int h, double sigma) {
        float[] out = new float[w * h]
        float s2 = (float) (sigma * sigma)
        for (int y = 1; y < h - 1; y++) {
            int row = y * w
            for (int x = 1; x < w - 1; x++) {
                int i = row + x
                out[i] = s2 * (4f * g[i] - g[i - 1] - g[i + 1] - g[i - w] - g[i + w])
            }
        }
        return out
    }

    // noise == null: [noise SD per scale]
    // otherwise: [best SNR over scales, best response, index of that scale, response at the big scale]
    static Object[] response(float[] raw, int w, int h, double[] sigmas, double sigmaBig, double[] noise) {
        if (noise == null) {
            double[] sd = new double[sigmas.length]
            for (int s = 0; s < sigmas.length; s++)
                sd[s] = madSigma(negLaplacian(blur(raw, w, h, sigmas[s]), w, h, sigmas[s]), 7)
            return [sd] as Object[]
        }
        float[] snr = new float[w * h]
        float[] best = new float[w * h]
        Arrays.fill(snr, -Float.MAX_VALUE)
        Arrays.fill(best, -Float.MAX_VALUE)
        byte[] scale = new byte[w * h]
        for (int s = 0; s < sigmas.length; s++) {
            float[] l = negLaplacian(blur(raw, w, h, sigmas[s]), w, h, sigmas[s])
            float inv = (float) (1.0 / noise[s])
            for (int i = 0; i < l.length; i++) {
                if (l[i] * inv > snr[i]) snr[i] = l[i] * inv
                if (l[i] > best[i]) { best[i] = l[i]; scale[i] = (byte) s }
            }
        }
        float[] big = negLaplacian(blur(raw, w, h, sigmaBig), w, h, sigmaBig)
        return [snr, best, scale, big] as Object[]
    }

    static double madSigma(float[] a, int step) {
        int n = (int) ((a.length + step - 1) / step)
        float[] s = new float[n]
        for (int i = 0, j = 0; i < a.length && j < n; i += step, j++) s[j] = a[i]
        Arrays.sort(s)
        float med = s[(int) (n / 2)]
        for (int j = 0; j < n; j++) s[j] = Math.abs(s[j] - med)
        Arrays.sort(s)
        return 1.4826 * s[(int) (n / 2)]
    }

    static double[] percentiles(float[] a, int step, double[] q) {
        int n = (int) ((a.length + step - 1) / step)
        float[] s = new float[n]
        for (int i = 0, j = 0; i < a.length && j < n; i += step, j++) s[j] = a[i]
        Arrays.sort(s)
        double[] out = new double[q.length]
        for (int k = 0; k < q.length; k++) out[k] = s[(int) Math.min(n - 1, Math.round(q[k] / 100 * (n - 1)))]
        return out
    }

    // bright regions wider than a spot: (raw > thr), opened with openRadius, dilated to marginRadius
    static byte[] bigMask(float[] raw, int w, int h, float thr, double openRadius, double marginRadius) {
        def bp = new ByteProcessor(w, h)
        byte[] b = (byte[]) bp.getPixels()
        for (int i = 0; i < raw.length; i++) b[i] = raw[i] > thr ? (byte) 255 : (byte) 0
        def rf = new RankFilters()
        rf.rank(bp, openRadius, RankFilters.MIN)
        rf.rank(bp, marginRadius, RankFilters.MAX)
        return b
    }
}
