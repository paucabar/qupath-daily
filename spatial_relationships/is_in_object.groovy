/**
 * Adds a 0/1 measurement to each source annotation telling whether it lies in an annotation of the container
 * class on the same plane (z/t).
 *
 * mode = "inside":     1 only if the source is completely inside a container (outline touching allowed).
 * mode = "intersects": 1 if the source touches or overlaps a container at all.
 * For the fraction of each object that overlaps a class, see peripheral_overlap_with_class.groovy.
 */

// ── Configuration ────────────────────────────────────────────────────────────
def sourceClassName    = "YOUR_SOURCE_CLASS"     // class to test for containment
def containerClassName = "YOUR_CONTAINER_CLASS"  // class acting as the container
def mode               = "inside"                // "inside" or "intersects" (see above)
// ─────────────────────────────────────────────────────────────────────────────

if (!(mode in ["inside", "intersects"])) {
    println "ERROR: mode must be \"inside\" or \"intersects\", not \"${mode}\""
    return
}

def annotations = getAnnotationObjects()

def sourceClass    = getPathClass(sourceClassName)
def containerClass = getPathClass(containerClassName)

def sourceAnnotations    = annotations.findAll { it.getPathClass() == sourceClass }
def containerAnnotations = annotations.findAll { it.getPathClass() == containerClass }

if (sourceAnnotations.isEmpty() || containerAnnotations.isEmpty()) {
    println "No ${sourceClassName} or ${containerClassName} annotations found!"
    return
}

def measurementName = mode == "inside" ? "In ${containerClassName} (bool)" : "Intersects ${containerClassName} (bool)"

sourceAnnotations.each { source ->
    def sourceGeom  = source.getROI().getGeometry()
    def sourcePlane = source.getROI().getImagePlane()
    def found = containerAnnotations.any { container ->
        if (container.getROI().getImagePlane() != sourcePlane)
            return false  // skip containers on different planes
        def containerGeom = container.getROI().getGeometry()
        return mode == "inside" ? containerGeom.covers(sourceGeom) : containerGeom.intersects(sourceGeom)
    }

    def ml = source.getMeasurementList()
    ml.put(measurementName, found ? 1d : 0d)
    ml.close()
}

println "Done! '${measurementName}' added to ${sourceAnnotations.size()} ${sourceClassName} annotations."
