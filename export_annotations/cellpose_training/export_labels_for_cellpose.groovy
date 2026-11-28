// Exports one image/mask pair per single-plane image (instance labels for Cellpose training).
// For z-stacks and time-lapses use export_labels_for_cellpose_all_zslices_and_timepoints.groovy.
// Based on the QuPath documentation example for exporting labelled images
// (https://qupath.readthedocs.io/en/stable/docs/advanced/exporting_annotations.html).

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName = "YOUR_CLASS_NAME"  // class name, null (all), or "" (unclassified)
double downsample   = 4.0
// ─────────────────────────────────────────────────────────────────────────────

def imageData = getCurrentImageData()
def hierarchy = imageData.getHierarchy()

def outputDir = buildFilePath(PROJECT_BASE_DIR, 'export')
mkdirs(outputDir)

def instanceBuilder = new LabeledImageServer.Builder(imageData)
    .backgroundLabel(0, ColorTools.BLACK)
    .downsample(downsample)
    .useAnnotations()
    .useInstanceLabels()
    .multichannelOutput(false)

if (targetClassName == "")
    instanceBuilder.useFilter(p -> p.isAnnotation() && p.getPathClass() == null)
else if (targetClassName != null)
    instanceBuilder.useFilter(p -> p.isAnnotation() && p.getPathClass() == getPathClass(targetClassName))

def instanceServer = instanceBuilder.build()

def server = imageData.getServer()
if (server.nZSlices() > 1 || server.nTimepoints() > 1) {
    println "SKIP '${server.getMetadata().getName()}': this script exports single-plane images only " +
            "(Z=${server.nZSlices()}, T=${server.nTimepoints()}); use export_labels_for_cellpose_all_zslices_and_timepoints.groovy"
    return
}
def region = RegionRequest.createInstance(server, downsample)

def name = GeneralTools.getNameWithoutExtension(imageData.getServer().getMetadata().getName())

def pathInstance = buildFilePath(outputDir, name + "_mask.tif")
def pathImage    = buildFilePath(outputDir, name + "_img.tif")

writeImageRegion(instanceServer, region, pathInstance)  // same region as the image, so the pair is aligned
writeImageRegion(server, region, pathImage)

println "Export complete: labels and image saved to '${outputDir}'."
