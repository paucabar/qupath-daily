/**
 * StarDist nucleus/cell detection on every z-slice and timepoint of a stack (fluorescence, one channel).
 *
 * Each plane is processed separately inside a temporary full-image annotation, which is removed afterwards;
 * each detected object keeps its z/t position. Objects already in the image are left untouched.
 * Detection is 2D per plane: objects are not linked across z-slices or timepoints.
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
int zStep = 1      // 1 = every slice, 2 = every other slice, etc.
int frameStep = 1  // 1 = every timepoint, 2 = every other timepoint, etc.
// ─────────────────────────────────────────────────────────────────────────────

// Customize how the StarDist detection should be applied
// Here some reasonable default options are specified
def stardist = StarDist2D
    .builder(modelPath)
    .channels('DAPI')            // Extract channel called 'DAPI' (or use its index, e.g. .channels(0))
    .normalizePercentiles(1, 99) // Percentile normalization
    .threshold(0.5)              // Probability (detection) threshold
    .pixelSize(0.5)              // Resolution for detection
    .cellExpansion(5)            // Expand nuclei to approximate cell boundaries
    .measureShape()              // Add shape measurements
    .measureIntensity()          // Add cell measurements (in all compartments)
    .createAnnotations()         // Generate annotation objects rather than detection objects; with cellExpansion,
                                 // each cell gives a cell-outline annotation containing a nucleus annotation
    .constrainToParent(true)     // Prevent nuclei/cells expanding beyond the parent annotation (default is true)
//  .classify("YOUR_CLASS_NAME") // PathClass to give newly created objects
    .build()

def imageData = getCurrentImageData()
def server = imageData.getServer()

for (int t = 0; t < server.nTimepoints(); t += frameStep) {
    for (int z = 0; z < server.nZSlices(); z += zStep) {
        println "Processing z = ${z}, t = ${t}"

        // Temporary full-image annotation on this plane; only this object is removed afterwards
        def temporary = PathObjects.createAnnotationObject(
            ROIs.createRectangleROI(0, 0, server.getWidth(), server.getHeight(), ImagePlane.getPlane(z, t)))
        addObject(temporary)

        stardist.detectObjects(imageData, [temporary])

        removeObjects([temporary], true)  // true = keep the detected objects
    }
}
stardist.close() // This can help clean up & regain memory
fireHierarchyUpdate()

println 'StarDist detection script done'
