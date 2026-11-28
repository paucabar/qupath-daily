// Renames the current project entry to <parent folder>_<file name without extension>.
// Run for project to rename all entries.

import qupath.lib.images.servers.ServerTools

// ── Configuration ────────────────────────────────────────────────────────────
// Strip ".tif" and anything after it from the image filename before renaming.
// Adjust the regex below if your files use a different extension.
def extensionPattern = /\.tif.*$/
// ─────────────────────────────────────────────────────────────────────────────

// Get project & current image
def project = getProject()
def imageData = getCurrentImageData()
def server = imageData.getServer()

// Get the URI of the image file
def uri = server.getURIs()[0]
def fileImage = new File(uri)

// Get parent folder name
def parentFolderName = fileImage.getParentFile().getName()

// Get image name without extension & trailing extra text
def imageName = fileImage.getName()
imageName = imageName.replaceFirst(extensionPattern, "")

// Build new name
def newName = "${parentFolderName}_${imageName}"

// Update the server metadata (optional, so the name shows in the viewer)
ServerTools.setImageName(server, newName)

// Update the project entry name
def entry = project.getEntry(imageData)
entry.setImageName(newName)

// Save the new name, and refresh the project list in the GUI (no-op when run headless)
project.syncChanges()
getQuPath()?.refreshProject()

print "Renamed project entry to: ${newName}"
