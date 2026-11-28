/**
 * Adds the centroid coordinates of a reference annotation (e.g. a landmark) to each target annotation,
 * in calibrated units (µm if the image has a pixel size, otherwise pixels).
 * Requires exactly one reference annotation.
 */

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName    = "YOUR_TARGET_CLASS"     // class to add coordinates to: name, null (all), or "" (unclassified)
def referenceClassName = "YOUR_REFERENCE_CLASS"  // class acting as reference (must have exactly 1 instance)
// ─────────────────────────────────────────────────────────────────────────────

def imageData = getCurrentImageData()
def hierarchy = imageData.getHierarchy()
def cal = imageData.getServer().getPixelCalibration()
def unit = cal.getPixelWidthUnit()

def referenceObjects = hierarchy.getAnnotationObjects().findAll { it.getPathClass() == getPathClass(referenceClassName) }
def targetObjects    = hierarchy.getAnnotationObjects().findAll {
    if (targetClassName == null) return true
    if (targetClassName == "") return it.getPathClass() == null
    return it.getPathClass() == getPathClass(targetClassName)
}.findAll { !(it in referenceObjects) }

if (referenceObjects.size() == 1) {
    def roi = referenceObjects[0].getROI()
    double referenceX = roi.getCentroidX() * cal.getPixelWidth().doubleValue()
    double referenceY = roi.getCentroidY() * cal.getPixelHeight().doubleValue()

    targetObjects.each { target ->
        def ml = target.getMeasurementList()
        ml.put("Centroid X ${unit} (RefObject)", referenceX)
        ml.put("Centroid Y ${unit} (RefObject)", referenceY)
        ml.close()
    }

    println "Added reference centroid coordinates (${unit}) to ${targetObjects.size()} ${targetClassName} objects."

} else if (referenceObjects.size() > 1) {
    println "Multiple ${referenceClassName} annotations found — this script only supports one."
} else {
    println "No ${referenceClassName} annotation found."
}
