/**
 * StarDist nucleus detection inside the annotations of one class (fluorescence, one channel).
 * Nuclei are created as annotations of class "Nucleus", children of the target annotations.
 *
 * Adapted from the StarDist detection script template in the QuPath documentation
 * (https://qupath.readthedocs.io/en/stable/docs/deep/stardist.html; QuPath StarDist extension, Pete Bankhead).
 */

import qupath.ext.stardist.StarDist2D

// ── Configuration ────────────────────────────────────────────────────────────
// Path to a StarDist model that takes a single channel as input (e.g. dsb2018_heavy_augment.pb).
// Models: https://github.com/qupath/models (check credit & reuse info before downloading)
def modelPath = "YOUR_MODEL_PATH"
def targetClassName = "YOUR_TARGET_CLASS"  // class of the annotations to detect in, null (all), or "" (unclassified)
// ─────────────────────────────────────────────────────────────────────────────

// Customize how the StarDist detection should be applied
// Here some reasonable default options are specified
def stardist = StarDist2D
    .builder(modelPath)
    .channels('DAPI')            // Extract channel called 'DAPI' (or use its index, e.g. .channels(0))
    .normalizePercentiles(1, 99) // Percentile normalization
    .threshold(0.5)              // Probability (detection) threshold
    .pixelSize(0.5)              // Resolution for detection
//  .cellExpansion(5)            // Expand nuclei to approximate cell boundaries
    .measureShape()              // Add shape measurements
    .measureIntensity()          // Add cell measurements (in all compartments)
    .createAnnotations()         // Generate annotation objects rather than detection objects
    .constrainToParent(true)     // Prevent nuclei/cells expanding beyond any parent annotations (default is true)
    .classify("Nucleus")         // Classify all created objects as 'Nucleus'
    .build()

// Annotations used as the 'parents' for detection
def pathObjects = getAnnotationObjects().findAll {
    if (targetClassName == null) return it.getPathClass() != getPathClass("Nucleus")
    if (targetClassName == "") return it.getPathClass() == null
    return it.getPathClass() == getPathClass(targetClassName)
}

def imageData = getCurrentImageData()
if (pathObjects.isEmpty()) {
    println "ERROR: no annotations of the target class found"
    stardist.close()
    return
}
stardist.detectObjects(imageData, pathObjects)
stardist.close() // This can help clean up & regain memory
println('Done!')
