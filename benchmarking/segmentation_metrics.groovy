/**
 * Segmentation accuracy of predicted objects against ground-truth annotations, for the current image.
 *
 * Ground truth = annotations of targetClassName; predictions = detections of predictedClassName.
 * Objects are only compared with objects on the same plane (z-slice and timepoint).
 *
 * For each IoU threshold from 0.50 to 0.90 (step 0.05), predictions are matched one-to-one to ground-truth
 * objects (greedy, highest IoU first; a pair matches when IoU >= threshold). Matched pairs are true positives
 * (TP), unmatched predictions false positives (FP) and unmatched ground-truth objects false negatives (FN);
 * precision = TP / (TP + FP), recall = TP / (TP + FN), F1 = 2PR / (P + R). Because every threshold is >= 0.5,
 * an object can overlap at most one other object above the threshold, so matching is unambiguous.
 *
 * Split events: ground-truth objects covered by 2+ predictions (intersection / prediction area >= 0.5 for each).
 * Merge events: predictions covering 2+ ground-truth objects (intersection / ground-truth area >= 0.5 for each).
 *
 * Results are printed for this image only; to summarise a project, run it per image and combine the TP/FP/FN
 * counts (pooled) or average the per-image F1 scores, and report which one you used.
 */

import org.locationtech.jts.geom.Geometry

// ── Configuration ────────────────────────────────────────────────────────────
def targetClassName    = "YOUR_TARGET_CLASS"     // class of ground-truth annotations: name, null (all), or "" (unclassified)
def predictedClassName = "YOUR_PREDICTED_CLASS"  // class of predicted detections: name, null (all), or "" (unclassified)
// ─────────────────────────────────────────────────────────────────────────────

// Class filter following the repository convention
def matchesClass(obj, className) {
    if (className == null) return true
    if (className == "") return obj.getPathClass() == null
    return obj.getPathClass() == getPathClass(className)
}

// Valid JTS geometry (self-intersecting outlines would otherwise make intersection() throw)
Geometry validGeometry(obj) {
    Geometry g = obj.getROI().getGeometry()
    return g.isValid() ? g : g.buffer(0)
}

// Fills the IoU, IoP (intersection over prediction) and IoT (intersection over target) matrices
// (rows = ground truth, columns = predictions) and computes metrics, splits and merges.
def assessSegmentation(targetObjects, predictedObjects) {
    int rows = targetObjects.size()
    int cols = predictedObjects.size()
    def iou = new double[rows][cols]
    def iop = new double[rows][cols]
    def iot = new double[rows][cols]

    def targetGeoms = targetObjects.collect { validGeometry(it) }
    def predictedGeoms = predictedObjects.collect { validGeometry(it) }

    for (int y = 0; y < rows; y++) {
        def targetPlane = targetObjects[y].getROI().getImagePlane()
        for (int x = 0; x < cols; x++) {
            if (predictedObjects[x].getROI().getImagePlane() != targetPlane)
                continue  // different z-slice or timepoint: no overlap
            Geometry g1 = targetGeoms[y]
            Geometry g2 = predictedGeoms[x]
            if (!g1.getEnvelopeInternal().intersects(g2.getEnvelopeInternal()))
                continue
            double intersection = g1.intersection(g2).getArea()
            if (intersection > 0) {
                double targetArea = g1.getArea()
                double predictionArea = g2.getArea()
                iou[y][x] = intersection / (targetArea + predictionArea - intersection)
                iop[y][x] = intersection / predictionArea
                iot[y][x] = intersection / targetArea
            }
        }
    }
    return [
        resultTable: assessAllThresholds(iou, rows, cols),
        splitEvents: countSplits(0.5, iop, rows, cols),
        mergeEvents: countMerges(0.5, iot, rows, cols)
    ]
}

// One-to-one greedy matching at one IoU threshold
def getMetrics(threshold, iou, int rows, int cols) {
    def pairs = []
    for (int y = 0; y < rows; y++)
        for (int x = 0; x < cols; x++)
            if (iou[y][x] >= threshold)
                pairs << [iou[y][x], y, x]
    pairs.sort { -it[0] }
    def usedTargets = [] as Set
    def usedPredictions = [] as Set
    int tp = 0
    pairs.each { p ->
        if (!(p[1] in usedTargets) && !(p[2] in usedPredictions)) {
            usedTargets << p[1]
            usedPredictions << p[2]
            tp++
        }
    }
    int fp = cols - tp
    int fn = rows - tp
    double precision = tp + fp > 0 ? tp / (double) (tp + fp) : 0d
    double recall = tp + fn > 0 ? tp / (double) (tp + fn) : 0d
    double f1 = precision + recall > 0 ? 2 * precision * recall / (precision + recall) : 0d
    return [IoU_Threshold: threshold, TP: tp, FP: fp, FN: fn, Precision: precision, Recall: recall, F1: f1]
}

// IoU thresholds 0.50, 0.55, ..., 0.90 (BigDecimal literals, so 0.90 is included exactly)
def assessAllThresholds(iou, int rows, int cols) {
    def thresholds = []
    for (def t = 0.5; t <= 0.9; t += 0.05)
        thresholds << t
    return thresholds.collect { getMetrics(it, iou, rows, cols) }
}

// Ground-truth objects (rows) covered by more than one prediction
def countSplits(threshold, iop, int rows, int cols) {
    int splits = 0
    for (int y = 0; y < rows; y++) {
        int n = 0
        for (int x = 0; x < cols; x++)
            if (iop[y][x] >= threshold) n++
        if (n > 1) splits++
    }
    return splits
}

// Predictions (columns) covering more than one ground-truth object
def countMerges(threshold, iot, int rows, int cols) {
    int merges = 0
    for (int x = 0; x < cols; x++) {
        int n = 0
        for (int y = 0; y < rows; y++)
            if (iot[y][x] >= threshold) n++
        if (n > 1) merges++
    }
    return merges
}

def targetObjects    = getAnnotationObjects().findAll { matchesClass(it, targetClassName) }
def predictedObjects = getDetectionObjects().findAll { matchesClass(it, predictedClassName) }

println "Comparing ${targetObjects.size()} targets vs ${predictedObjects.size()} predictions"

def result = assessSegmentation(targetObjects, predictedObjects)

result.resultTable.each { println it }
println "Splits: ${result.splitEvents}"
println "Merges: ${result.mergeEvents}"
