/**
 * Sholl analysis of annotation outlines (e.g. a traced neuron as one polygon): number of times the outline's
 * foreground crosses circles of increasing radius around a centre.
 *
 * Radii are in pixels (the measurement names say so); the critical radius is also given in calibrated units
 * when the image has a pixel size. Pieces of a circle that cross the same process are merged, and slivers
 * shorter than minArcLength pixels (where a circle runs along an outline) are ignored.
 */

import org.locationtech.jts.geom.*
import org.locationtech.jts.algorithm.construct.MaximumInscribedCircle
import org.locationtech.jts.operation.linemerge.LineMerger

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName = "Neuron"      // class of annotations to process: name, null (all), or "" (unclassified)
def centerMode      = "child_point" // "child_point" | "auto"
//   child_point: center is a point annotation that is a direct child of the
//                neuron annotation (select neuron → add point child annotation)
//   auto:        center is the pole of the largest inscribed circle (JTS
//                MaximumInscribedCircle); requires QuPath 0.4+ / JTS 1.17+
def startRadius     = 1             // first radius (pixels)
def endRadius       = null          // null = auto-compute per annotation
                                    //        (max vertex distance from center)
def stepSize        = 1             // radius increment (pixels)
def minArcLength    = 0.5           // ignore intersection pieces shorter than this (pixels)
// ─────────────────────────────────────────────────────────────────────────────

def annotations = getAnnotationObjects().findAll {
    if (it.getROI().isPoint()) return false  // centre points are not outlines
    if (targetClassName == null) return true
    if (targetClassName == "") return it.getPathClass() == null
    return it.getPathClass() == getPathClass(targetClassName)
}
def cal = getCurrentServer().getPixelCalibration()

if (annotations.isEmpty()) {
    print "No annotations of class '${targetClassName}' found."
    return
}
print "Found ${annotations.size()} annotations."

def gf = new GeometryFactory()

// Count contiguous arc segments of a geometry, ignoring tangential Point touches.
// Matches SNT's convention: 1 count per foreground segment crossing the circle,
// not 1 per entry/exit pair. Pieces sharing an endpoint are merged first: JTS splits
// the circle at its start vertex, which would otherwise count one crossing twice.
def countArcs = { Geometry g ->
    if (g.isEmpty()) return 0
    def merger = new LineMerger()
    for (int i = 0; i < g.getNumGeometries(); i++) {
        def sub = g.getGeometryN(i)
        if (sub instanceof LineString) merger.add(sub)
    }
    return merger.getMergedLineStrings().count { it.getLength() >= minArcLength }
}

int measured = 0, skippedCount = 0

annotations.eachWithIndex { annotation, idx ->
    def annotGeom = annotation.getROI().getGeometry()

    // ── Resolve center ────────────────────────────────────────────────────────
    double cx, cy
    if (centerMode == "child_point") {
        def pts = annotation.getChildObjects().findAll { it.getROI().isPoint() }
        if (pts.isEmpty()) {
            print "ROI ${idx}: no center point child annotation — skipped"
            skippedCount++
            return
        }
        if (pts.size() > 1) {
            print "ROI ${idx}: ${pts.size()} center point children found (expected 1) — skipped"
            skippedCount++
            return
        }
        cx = pts[0].getROI().getCentroidX()
        cy = pts[0].getROI().getCentroidY()
        if (!annotGeom.contains(gf.createPoint(new Coordinate(cx, cy))))
            print "ROI ${idx}: center point lies outside annotation boundary — proceeding"
    } else {
        def mic = new MaximumInscribedCircle(annotGeom, 1.0)
        def c   = mic.getCenter().getCoordinate()
        cx = c.x; cy = c.y
    }

    // ── Effective end radius ──────────────────────────────────────────────────
    double effectiveEnd = (endRadius != null) ? endRadius :
        annotGeom.getCoordinates()
            .collect { Math.hypot(it.x - cx, it.y - cy) }
            .max()

    if (effectiveEnd < startRadius) {
        print "ROI ${idx}: effective end radius (${String.format('%.1f', effectiveEnd)}) < startRadius — skipped"
        skippedCount++
        return
    }

    int effectiveEndInt = (int) Math.ceil(effectiveEnd)
    int digits = String.valueOf(effectiveEndInt).length()

    // ── Sholl profile ─────────────────────────────────────────────────────────
    def centerPt = gf.createPoint(new Coordinate(cx, cy))
    List<Integer> profile = []
    List<Integer> radii   = []

    for (int r = startRadius; r <= effectiveEndInt; r += stepSize) {
        // quadSegs controls circle approximation quality: ~1 sample per pixel
        // of circumference so thin processes are not missed at large radii.
        int quadSegs = Math.max(16, (int)(Math.PI * r))
        def ring     = centerPt.buffer(r, quadSegs).getBoundary()
        def result   = annotGeom.intersection(ring)
        profile << countArcs(result)
        radii   << r
    }

    if (profile.every { it == 0 })
        print "ROI ${idx}: all intersection counts are zero — check center placement and annotation class"

    // ── Summary stats ─────────────────────────────────────────────────────────
    int    maxCount    = profile.max()
    int    critRadius  = radii[profile.indexOf(maxCount)]
    double meanCount   = (profile.sum() as double) / profile.size()
    double sumCount    = profile.sum() as double

    // ── Write measurements ────────────────────────────────────────────────────
    def ml = annotation.getMeasurementList()
    profile.eachWithIndex { count, i ->
        ml.put(String.format("Sholl: r=%0${digits}d px", radii[i]), count as double)
    }
    ml.put("Sholl: Max Intersections",  maxCount as double)
    ml.put("Sholl: Critical Radius (px)", critRadius as double)
    if (cal.hasPixelSizeMicrons())
        ml.put("Sholl: Critical Radius (µm)", critRadius * cal.getAveragedPixelSizeMicrons())
    ml.put("Sholl: Mean Intersections", meanCount)
    ml.put("Sholl: Sum Intersections",  sumCount)
    ml.close()

    print "ROI ${idx}: max=${maxCount} at r=${critRadius}  sum=${(int)sumCount}  radii=${radii.size()}"
    measured++
}

fireHierarchyUpdate()
print "Done. Measured: ${measured}  Skipped: ${skippedCount}  Total: ${annotations.size()}"
