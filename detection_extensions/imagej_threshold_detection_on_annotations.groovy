/**
 * Thresholded area inside target annotations, using an ImageJ automatic threshold method.
 *
 * The chosen channel of the whole image is thresholded with an ImageJ method (e.g. "Otsu", "Triangle",
 * "Li"; bright foreground on a dark background). For each target annotation, the part of the thresholded
 * area that lies inside it becomes a new annotation of thresholdedClassName (child of the target after
 * resolveHierarchy). Targets with no thresholded pixels get no new annotation.
 *
 * Single-plane (2D) images only.
 */

import ij.ImagePlus
import ij.process.ImageProcessor
import qupath.imagej.processing.SimpleThresholding
import qupath.imagej.tools.IJTools
import qupath.lib.regions.ImagePlane
import qupath.lib.roi.GeometryTools

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName      = "YOUR_TARGET_CLASS"       // class of the annotations to threshold within
def thresholdedClassName = "YOUR_THRESHOLDED_CLASS"  // class given to the new annotations
def thresholdMethod      = "Otsu"                    // ImageJ method: Default, Huang, Li, Otsu, Triangle, ...
int channel              = 1                         // channel to threshold (1-based)
// ─────────────────────────────────────────────────────────────────────────────

def imageData = getCurrentImageData()
def server = imageData.getServer()
if (server.nZSlices() > 1 || server.nTimepoints() > 1) {
    println "ERROR: single-plane images only (Z=${server.nZSlices()}, T=${server.nTimepoints()})"
    return
}

def targets = getAnnotationObjects().findAll { it.getPathClass() == getPathClass(targetClassName) }
if (targets.isEmpty()) {
    println "No '${targetClassName}' annotations found"
    return
}

// Whole image at full resolution
def request = RegionRequest.createInstance(server, 1.0)
ImagePlus imp = IJTools.convertToImagePlus(server, request).getImage()
imp.setC(channel)
ImageProcessor ip = imp.getProcessor()
ip.setAutoThreshold(thresholdMethod, true, ImageProcessor.NO_LUT_UPDATE)  // true = dark background
println "Threshold (${thresholdMethod}, channel ${channel}): ${ip.getMinThreshold()} - ${ip.getMaxThreshold()}"

// Multi-part ROI with all thresholded pixels
def thresholdedROI = SimpleThresholding.thresholdToROI(ip, request)
if (thresholdedROI == null) {
    println "No pixels above the threshold"
    return
}
def thresholdedGeometry = thresholdedROI.getGeometry()

def newObjects = []
targets.each { target ->
    def intersection = thresholdedGeometry.intersection(target.getROI().getGeometry())
    if (intersection.isEmpty() || intersection.getArea() == 0)
        return
    def roi = GeometryTools.geometryToROI(intersection, ImagePlane.getDefaultPlane())
    newObjects << PathObjects.createAnnotationObject(roi, getPathClass(thresholdedClassName))
}
addObjects(newObjects)
resolveHierarchy()

println "Added ${newObjects.size()} '${thresholdedClassName}' annotations in ${targets.size()} '${targetClassName}' annotations"
