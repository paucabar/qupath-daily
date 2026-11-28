/**
 * Remove annotations that touch (or are within a set distance of) the image border, e.g. objects cut by
 * the edge of the field of view, whose size and shape cannot be measured.
 *
 * Works on every z-slice and timepoint. Only annotations of the target class are tested; all other objects
 * are left untouched. For detections, use remove_detections_at_image_boundaries.groovy.
 *
 * An object is within distancePixels of the border when its bounding box is: for the straight edges of the
 * image this is the same as the minimum distance from the object outline to the edge.
 *
 * Based on an approach by Pete Bankhead
 * (https://forum.image.sc/t/remove-detected-objects-touching-annotations-border/49053).
 * @author Pau Carrillo-Barberà
 */

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName   = "YOUR_CLASS_NAME"  // class name, null (all), or "" (unclassified)
double distancePixels = 1.0                // remove objects within this distance (pixels) of the border (0 = touching)
// ─────────────────────────────────────────────────────────────────────────────

def server = getCurrentServer()
double width  = server.getWidth()
double height = server.getHeight()

def targets = getAnnotationObjects().findAll {
    if (targetClassName == null) return true
    if (targetClassName == "") return it.getPathClass() == null
    return it.getPathClass() == getPathClass(targetClassName)
}

def toRemove = targets.findAll {
    def r = it.getROI()
    r.getBoundsX() <= distancePixels ||
        r.getBoundsY() <= distancePixels ||
        r.getBoundsX() + r.getBoundsWidth() >= width - distancePixels ||
        r.getBoundsY() + r.getBoundsHeight() >= height - distancePixels
}

println "Removing ${toRemove.size()} of ${targets.size()} annotations within ${distancePixels} pixels of the image border"
removeObjects(toRemove, true)  // true = keep their child objects
fireHierarchyUpdate()
println "Done!"
