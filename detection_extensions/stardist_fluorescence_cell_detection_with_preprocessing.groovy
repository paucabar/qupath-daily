/**
 * StarDist nucleus/cell detection on a single-plane image (fluorescence, one channel), with an extra
 * preprocessing step (square root, which compresses bright nuclei relative to dim ones) before detection.
 *
 * By default the whole image is processed. Set processSelectedOnly = true to run only inside the
 * annotations currently selected (useful while testing parameters). For z-stacks and time-lapses, use
 * stardist_fluorescence_cell_detection_zstack.groovy.
 *
 * Adapted from the StarDist detection script template in the QuPath documentation
 * (https://qupath.readthedocs.io/en/stable/docs/deep/stardist.html; QuPath StarDist extension, Pete Bankhead).
 */

import qupath.ext.stardist.StarDist2D
import qupath.lib.objects.PathObjects
import qupath.lib.regions.ImagePlane
import qupath.lib.roi.ROIs

// ── Configuration ────────────────────────────────────────────────────────────
// Path to a StarDist model that takes a single channel as input (e.g. dsb2018_heavy_augment.pb).
// Models: https://github.com/qupath/models (check credit & reuse info before downloading)
def modelPath = "YOUR_MODEL_PATH"
boolean processSelectedOnly = false  // true: only inside the selected annotations; false: whole image
// ─────────────────────────────────────────────────────────────────────────────

// Customize how the StarDist detection should be applied
// Here some reasonable default options are specified
def stardist = StarDist2D
    .builder(modelPath)
    .channels('DAPI')            // Extract channel called 'DAPI' (or use its index, e.g. .channels(0))
    .normalizePercentiles(1, 99) // Percentile normalization
    .preprocess(                 // Extra preprocessing steps, applied sequentially
        ImageOps.Core.sqrt()
        )
    .threshold(0.5)              // Probability (detection) threshold
    .pixelSize(0.5)              // Resolution for detection
    .cellExpansion(2)            // Expand nuclei to approximate cell boundaries
    .measureShape()              // Add shape measurements
    .measureIntensity()          // Add cell measurements (in all compartments)
    .classify("YOUR_CLASS_NAME") // PathClass to give newly created objects
//  .createAnnotations()         // Make annotations instead of detections. This ignores cellExpansion
//  .simplify(0)                 // Simplification 1.6 by default, set to 0 to keep the outlines as precise as possible
    .build()

def imageData = getCurrentImageData()
def server = imageData.getServer()

def parents
def temporary = null
if (processSelectedOnly) {
    parents = getSelectedObjects().findAll { it.isAnnotation() }
    if (parents.isEmpty()) {
        println "ERROR: processSelectedOnly = true but no annotation is selected"
        stardist.close()
        return
    }
} else {
    // Temporary full-image annotation; only this object is removed afterwards
    temporary = PathObjects.createAnnotationObject(
        ROIs.createRectangleROI(0, 0, server.getWidth(), server.getHeight(), ImagePlane.getDefaultPlane()))
    addObject(temporary)
    parents = [temporary]
}

stardist.detectObjects(imageData, parents)
stardist.close() // This can help clean up & regain memory

if (temporary != null)
    removeObjects([temporary], true)  // true = keep the detected objects
fireHierarchyUpdate()

println('StarDist detection script done')
