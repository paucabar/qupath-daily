import qupath.lib.regions.RegionRequest

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName = "YOUR_CLASS_NAME"  // class name, or "" (unclassified) -- no "null/all" option here,
                                          // since the border label below only makes sense for one class at a time
double downsample   = 1.0

// Optional border/boundary label: separates touching/adjacent instances via
// connected-components after removing border pixels downstream. Leave false
// for plain binary semantic export.
boolean includeBorder    = false
int     borderThickness  = 2   // pixels at this export's own (downsampled) resolution
int     borderLabelValue = 2   // interior = 1, border = borderLabelValue
boolean skipEmptyPlanes  = true  // true: export only planes (z/t) that contain at least one matching annotation;
                                 // false: also export unannotated planes as all-background labels
// ─────────────────────────────────────────────────────────────────────────────

def imageData = getCurrentImageData()
def server    = imageData.getServer()

def outputDir = buildFilePath(PROJECT_BASE_DIR, 'export_semantic_zstack')
mkdirs(outputDir)

def labelDir = buildFilePath(outputDir, 'labels')
mkdirs(labelDir)
def imageDir = buildFilePath(outputDir, 'images')
mkdirs(imageDir)

def width       = server.getWidth()
def height      = server.getHeight()
def nTimepoints = server.nTimepoints()
def nSlices     = server.nZSlices()

def name = GeneralTools.getNameWithoutExtension(server.getMetadata().getName())

def pathClassFilter = targetClassName == "" ? null : getPathClass(targetClassName)
int nExported = 0, nSkipped = 0

for (int timepoint = 0; timepoint < nTimepoints; timepoint++) {
    for (int zSlice = 0; zSlice < nSlices; zSlice++) {
        final int z = zSlice
        final int t = timepoint
        def onPlane = { p ->
            p.isAnnotation() &&
                p.getPathClass() == pathClassFilter &&
                p.getROI().getImagePlane().getZ() == z &&
                p.getROI().getImagePlane().getT() == t
        }
        if (skipEmptyPlanes && !imageData.getHierarchy().getAnnotationObjects().any(onPlane)) {
            nSkipped++
            continue
        }
        println "Timepoint: $t, Z-slice: $z"

        def region = RegionRequest.createInstance(server.getPath(), downsample, 0, 0, width, height, z, t)

        def labelBuilder = new LabeledImageServer.Builder(imageData)
            .backgroundLabel(0, ColorTools.BLACK)
            .downsample(downsample)
            .useAnnotations()
            .multichannelOutput(false)

        if (targetClassName == "")
            labelBuilder.addUnclassifiedLabel(1)
        else
            labelBuilder.addLabel(targetClassName, 1)

        if (includeBorder) {
            labelBuilder
                .lineThickness(borderThickness)
                .setBoundaryLabel(targetClassName + ' border', borderLabelValue)
        }

        labelBuilder.useFilter(onPlane)

        def labelServer = labelBuilder.build()

        def pathLabel = buildFilePath(labelDir, "${name}_slice${z}_frame${t}.tif")
        def pathImage = buildFilePath(imageDir, "${name}_slice${z}_frame${t}.tif")

        // Paired raw-image export at the SAME downsample, so image/label pairs
        // are pixel-aligned without needing to replicate QuPath's resampling downstream.
        writeImageRegion(labelServer, region, pathLabel)
        writeImageRegion(server, region, pathImage)
        nExported++
    }
}

println "Export complete: ${nExported} plane(s) saved to '${outputDir}'" + (skipEmptyPlanes ? ", ${nSkipped} plane(s) without matching annotations skipped." : ".")
