import qupath.lib.images.servers.LabeledImageServer

// Exports one binary mask (255 = object, 0 = background) per annotation, cropped to the annotation's bounding box.
// Each mask contains only that annotation, not neighbouring objects that fall inside the box.

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName = ""    // class name, null (all), or "" (unclassified)
double downsample   = 1.0
// ─────────────────────────────────────────────────────────────────────────────

def imageData = getCurrentImageData()
def name = GeneralTools.getNameWithoutExtension(imageData.getServer().getMetadata().getName())

def pathOutput = buildFilePath(PROJECT_BASE_DIR, 'export_bbs')
mkdirs(pathOutput)

def selectedAnnotations
if (targetClassName == null)
    selectedAnnotations = getAnnotationObjects()
else if (targetClassName == "")
    selectedAnnotations = getAnnotationObjects().findAll { it.getPathClass() == null }
else
    selectedAnnotations = getAnnotationObjects().findAll { it.getPathClass() == getPathClass(targetClassName) }

selectedAnnotations.eachWithIndex { annotation, i ->
    def builder = new LabeledImageServer.Builder(imageData)
        .backgroundLabel(0, ColorTools.WHITE)
        .downsample(downsample)
        .useAnnotations()
        .useFilter(p -> p == annotation)  // only this annotation
        .multichannelOutput(false)
    def pc = annotation.getPathClass()
    if (pc == null) builder.addUnclassifiedLabel(255)
    else builder.addLabel(pc, 255)
    def labelServer = builder.build()

    def region = RegionRequest.createInstance(labelServer.getPath(), downsample, annotation.getROI())
    def outputPath = buildFilePath(pathOutput, name + '_Region_' + (i + 1) + '.tif')
    writeImageRegion(labelServer, region, outputPath)
}

println "Exported ${selectedAnnotations.size()} annotation masks to 'export_bbs'."
