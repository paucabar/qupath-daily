import qupath.lib.regions.RegionRequest

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName = "YOUR_CLASS_NAME"  // class name, null (all), or "" (unclassified)
double downsample   = 1.0
boolean skipEmptyPlanes = true  // true: export only planes (z/t) that contain at least one matching annotation
// ─────────────────────────────────────────────────────────────────────────────
//
// Exports one image/mask pair per plane (z-slice x timepoint). With skipEmptyPlanes = false, planes without
// annotations are exported with an empty mask, which teaches the model that everything in them is background.
// Keep it false only if every plane has been fully annotated, including planes that truly contain no objects.

def imageData = getCurrentImageData()
def hierarchy = imageData.getHierarchy()

def outputDir = buildFilePath(PROJECT_BASE_DIR, 'export_cellpose')
mkdirs(outputDir)

def server = imageData.getServer()
def width       = server.getWidth()
def height      = server.getHeight()
def nTimepoints = server.nTimepoints()
def nSlices     = server.nZSlices()

def name = GeneralTools.getNameWithoutExtension(imageData.getServer().getMetadata().getName())

// Class criterion shared by the plane check and the label export
def targetClass = (targetClassName != null && targetClassName != "") ? getPathClass(targetClassName) : null
def matchesClass = { p ->
    if (targetClassName == null) return true
    if (targetClassName == "") return p.getPathClass() == null
    return p.getPathClass() == targetClass
}

int nExported = 0, nSkipped = 0
for (int timepoint = 0; timepoint < nTimepoints; timepoint++) {
    for (int zSlice = 0; zSlice < nSlices; zSlice++) {
        final int z = zSlice
        final int t = timepoint
        def onPlane = { p ->
            p.isAnnotation() && matchesClass(p) &&
                p.getROI().getImagePlane().getZ() == z &&
                p.getROI().getImagePlane().getT() == t
        }

        if (skipEmptyPlanes && !hierarchy.getAnnotationObjects().any(onPlane)) {
            nSkipped++
            continue
        }
        println "Timepoint: $t, Z-slice: $z"

        def region = RegionRequest.createInstance(server.getPath(), downsample, 0, 0, width, height, z, t)

        def instanceServer = new LabeledImageServer.Builder(imageData)
            .backgroundLabel(0, ColorTools.BLACK)
            .downsample(downsample)
            .useAnnotations()
            .useInstanceLabels()
            .multichannelOutput(false)
            .useFilter(onPlane)
            .build()

        def pathInstance = buildFilePath(outputDir, name + "_slice${z}_frame${t}_mask.tif")
        def pathImage    = buildFilePath(outputDir, name + "_slice${z}_frame${t}_img.tif")

        writeImageRegion(instanceServer, region, pathInstance)
        writeImageRegion(server, region, pathImage)
        nExported++
    }
}

println "Export complete: ${nExported} plane(s) exported" + (skipEmptyPlanes ? ", ${nSkipped} plane(s) without matching annotations skipped." : ".")
