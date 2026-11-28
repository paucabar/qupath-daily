/**
 * Creates cell objects from pairs of annotations: a cell (cytoplasm) outline containing one nucleus.
 *
 * For each annotation of cytoplasmClassName, the nucleus annotations whose centroid lies inside it (same plane)
 * are found. With exactly one nucleus, the two annotations are replaced by one cell object (cell outline +
 * nucleus) with intensity and shape measurements. Outlines with no nucleus or several nuclei are left
 * unchanged and reported, so they can be corrected and the script run again.
 */

import qupath.lib.analysis.features.ObjectMeasurements
import qupath.lib.objects.PathObjects

// ── Configuration ────────────────────────────────────────────────────────────
def nucleusClassName   = "Nucleus"          // class name for nucleus annotations
def cytoplasmClassName = "YOUR_CELL_CLASS"  // class name for cell (cytoplasm) annotations
def downsample         = 1                  // resolution for intensity measurements
// ─────────────────────────────────────────────────────────────────────────────

def nucleusClass = getPathClass(nucleusClassName)
def cytoplasms = getAnnotationObjects().findAll { it.getPathClass() == getPathClass(cytoplasmClassName) }
def nuclei     = getAnnotationObjects().findAll { it.getPathClass() == nucleusClass }

def cells = []
def used = []
def noNucleus = 0, severalNuclei = 0
cytoplasms.each { cyto ->
    def roi = cyto.getROI()
    def inside = nuclei.findAll { n ->
        def nr = n.getROI()
        nr.getImagePlane() == roi.getImagePlane() && roi.contains(nr.getCentroidX(), nr.getCentroidY())
    }
    if (inside.size() == 1) {
        cells << PathObjects.createCellObject(roi, inside[0].getROI(), cyto.getPathClass())
        used << cyto << inside[0]
    } else if (inside.isEmpty()) {
        noNucleus++
    } else {
        severalNuclei++
    }
}

removeObjects(used, true)
addObjects(cells)

// Cell measurements (intensity in all compartments, cell and nucleus shape)
def server = getCurrentServer()
def cal = server.getPixelCalibration()
def measurements = ObjectMeasurements.Measurements.values() as List
def compartments = ObjectMeasurements.Compartments.values() as List
def shape        = ObjectMeasurements.ShapeFeatures.values() as List
cells.each { cell ->
    ObjectMeasurements.addIntensityMeasurements(server, cell, downsample, measurements, compartments)
    ObjectMeasurements.addCellShapeMeasurements(cell, cal, shape)
}
fireHierarchyUpdate()

println "Created ${cells.size()} cells from ${cytoplasms.size()} '${cytoplasmClassName}' annotations"
if (noNucleus || severalNuclei)
    println "Left unchanged: ${noNucleus} without a '${nucleusClassName}' and ${severalNuclei} with several - correct them and run again"
