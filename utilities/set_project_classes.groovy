// Sets the list of classes available in the project (Annotations tab), replacing the current list.
// Needs the QuPath GUI (it changes the class list shown in the interface); it does nothing when run headless.

import javafx.application.Platform

// ── Configuration ────────────────────────────────────────────────────────────
// Class names (must be unique) and colours (red, green, blue, 0-255)
def classes = [
    ['CLASS1_NAME', 255, 0, 255],
    ['CLASS2_NAME', 0, 0, 255],
    ['CLASS3_NAME', 255, 0, 0],
]
// ─────────────────────────────────────────────────────────────────────────────

def qupath = getQuPath()
if (qupath == null) {
    println "ERROR: needs the QuPath GUI"
    return
}
// Platform.runLater to call on the correct (UI) thread
Platform.runLater {
    def pathClasses = [getPathClass(null)]  // keep "unclassified" first: it is needed
    classes.each { c -> pathClasses << getPathClass(c[0], makeRGB(c[1], c[2], c[3])) }
    qupath.getAvailablePathClasses().setAll(pathClasses)
}
println "Project classes set: ${classes*.getAt(0)}"
