// Renames the current project entry to <parent folder>_<file name>, after removing an optional suffix from the
// folder name (e.g. "Cycle") and the file extension. Run for project to rename all entries.

import qupath.lib.images.servers.ServerTools

// ── Configuration ────────────────────────────────────────────────────────────
def folderSuffixToStrip = null           // regex: suffix to remove from the parent folder name, e.g. /[_ ]?Cycle$/; null = none
def extensionPattern    = /\.[^.]+$/     // regex: file extension (and anything after) to strip, e.g. /\.oif.*$/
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

// Replace spaces with underscores
parentFolderName = parentFolderName.replaceAll("\\s+", "_")

// Remove the configured suffix (e.g. trailing "_Cycle", " Cycle" or "Cycle")
if (folderSuffixToStrip != null)
    parentFolderName = parentFolderName.replaceFirst(folderSuffixToStrip, "")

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
