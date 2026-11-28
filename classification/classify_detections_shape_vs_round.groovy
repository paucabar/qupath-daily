// Reclassifies detections by their "Circularity" measurement (add it first, e.g. with
// basic_measurements/add_circularity_and_solidity.groovy): elongated/irregular objects (circularity below the
// threshold) get lowClassName, round objects get highClassName. Objects without the measurement are unchanged.

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName       = "YOUR_TARGET_CLASS"  // class of detections to reclassify: name, null (all), or "" (unclassified)
def circularityThreshold  = 0.5                  // circularity below this -> lowClassName, otherwise highClassName
def lowClassName          = "Positive"           // class for elongated/irregular objects
def highClassName         = "Negative"           // class for round objects
// ─────────────────────────────────────────────────────────────────────────────

def detections = getDetectionObjects().findAll {
    if (targetClassName == null) return true
    if (targetClassName == "") return it.getPathClass() == null
    return it.getPathClass() == getPathClass(targetClassName)
}

if (detections.isEmpty()) {
    println "No detections found for class '${targetClassName}'"
    return
}

int nLow = 0, nHigh = 0, nMissing = 0
detections.each { detection ->
    def circularity = detection.getMeasurementList().get("Circularity")
    if (Double.isNaN(circularity)) {
        nMissing++
        return
    }
    boolean low = circularity < circularityThreshold
    detection.setPathClass(getPathClass(low ? lowClassName : highClassName))
    if (low) nLow++ else nHigh++
}

fireHierarchyUpdate()
println "Reclassified ${nLow} as ${lowClassName} and ${nHigh} as ${highClassName}" +
        (nMissing ? "; ${nMissing} without a Circularity measurement left unchanged" : "")
