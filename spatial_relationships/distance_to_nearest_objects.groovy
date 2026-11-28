/**
 * Adds to each source annotation the distance to the nearest annotation of the target class on the same
 * plane (z/t), in calibrated units.
 *
 * The distance is edge to edge (between outlines), so it is 0 for objects that touch or overlap.
 * NaN is written when there is no target annotation on the same plane.
 */

// ── Configuration ────────────────────────────────────────────────────────────
def sourceClassName = "YOUR_SOURCE_CLASS"  // class to measure from
def targetClassName = "YOUR_TARGET_CLASS"  // class to measure to
// ─────────────────────────────────────────────────────────────────────────────

def annotations = getAnnotationObjects()

def sourceClass = getPathClass(sourceClassName)
def targetClass = getPathClass(targetClassName)

def sourceAnnotations = annotations.findAll { it.getPathClass() == sourceClass }
def targetAnnotations = annotations.findAll { it.getPathClass() == targetClass }

if (sourceAnnotations.isEmpty() || targetAnnotations.isEmpty()) {
    println "No ${sourceClassName} or ${targetClassName} annotations found!"
    return
}

def cal = getCurrentServer().getPixelCalibration()
def pixelSize = cal.getAveragedPixelSize()
def unit = cal.getPixelWidthUnit()

int nWithoutTarget = 0
sourceAnnotations.each { source ->
    def sourceGeom = source.getROI().getGeometry()
    def sourcePlane = source.getROI().getImagePlane()

    def minDistance = Double.NaN
    targetAnnotations.each { target ->
        if (target.getROI().getImagePlane() != sourcePlane)
            return  // skip targets on different planes
        def distance = sourceGeom.distance(target.getROI().getGeometry())
        if (Double.isNaN(minDistance) || distance < minDistance)
            minDistance = distance
    }
    if (Double.isNaN(minDistance))
        nWithoutTarget++

    def ml = source.getMeasurementList()
    ml.put("Distance to nearest ${targetClassName} (${unit})", minDistance * pixelSize)  // NaN stays NaN
    ml.close()
}

println "Done! Distance measurements added to ${sourceAnnotations.size()} ${sourceClassName} annotations" +
        (nWithoutTarget ? " (${nWithoutTarget} without a ${targetClassName} on the same plane: NaN)." : ".")
