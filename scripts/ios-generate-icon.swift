// Deterministic vector artwork for the preview app; no external image assets.
import AppKit
let output = CommandLine.arguments[1]
let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: 1024, pixelsHigh: 1024,
    bitsPerSample: 8, samplesPerPixel: 3, hasAlpha: false, isPlanar: false,
    colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
NSGraphicsContext.saveGraphicsState()
NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: bitmap)
NSColor(calibratedRed: 0.10, green: 0.32, blue: 0.65, alpha: 1).setFill()
NSBezierPath(rect: NSRect(x: 0, y: 0, width: 1024, height: 1024)).fill()
NSColor.white.setFill()
NSBezierPath(roundedRect: NSRect(x: 190, y: 180, width: 644, height: 640), xRadius: 60, yRadius: 60).fill()
NSColor(calibratedRed: 0.26, green: 0.72, blue: 0.77, alpha: 1).setFill()
NSBezierPath(rect: NSRect(x: 190, y: 660, width: 644, height: 90)).fill()
for row in 0..<3 { for column in 0..<3 {
    NSBezierPath(roundedRect: NSRect(x: 270 + column * 170, y: 270 + row * 120, width: 120, height: 70), xRadius: 12, yRadius: 12).fill()
} }
NSGraphicsContext.restoreGraphicsState()
try bitmap.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: output))
