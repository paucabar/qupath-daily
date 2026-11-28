import qupath.lib.regions.RegionRequest
import static qupath.lib.gui.scripting.QPEx.*

// Exports the image (full resolution) and all objects of the image (annotations and detections) as GeoJSON.
// GeoJSON coordinates are always in full-resolution pixels, so the image is written at full resolution too;
// for a downsampled copy, rescale the coordinates by the same factor.

def imageData = getCurrentImageData()
def server = imageData.getServer()

def outputDir = buildFilePath(PROJECT_BASE_DIR, "raw_export")
mkdirs(outputDir)

def name = GeneralTools.getNameWithoutExtension(server.getMetadata().getName())
def pathImage   = buildFilePath(outputDir, name + ".tif")
def pathGeoJSON = buildFilePath(outputDir, name + ".geojson")

def request = RegionRequest.createInstance(server, 1.0)
writeImageRegion(server, request, pathImage)

exportAllObjectsToGeoJson(pathGeoJSON, "FEATURE_COLLECTION")

println "Export complete: raw image and all objects saved to 'raw_export'."
