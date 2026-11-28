// Sets the pixel size of the current image (e.g. for files without calibration metadata).
// Run for project to apply the same pixel size to every image.

// ── Configuration ────────────────────────────────────────────────────────────
def pixelWidthMicrons  = -1  // pixel width in µm (replace -1)
def pixelHeightMicrons = -1  // pixel height in µm (replace -1; usually the same as the width)
// ─────────────────────────────────────────────────────────────────────────────

if (pixelWidthMicrons <= 0 || pixelHeightMicrons <= 0) {
    println "ERROR: set pixelWidthMicrons and pixelHeightMicrons (in µm) before running"
    return
}
setPixelSizeMicrons(pixelWidthMicrons, pixelHeightMicrons)
println "Pixel size set to ${pixelWidthMicrons} x ${pixelHeightMicrons} µm"
