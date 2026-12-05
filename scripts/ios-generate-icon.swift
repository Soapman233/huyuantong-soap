// Deterministic vector artwork, rendered directly into an opaque bitmap.
import Foundation
import CoreGraphics
import ImageIO
import UniformTypeIdentifiers
let output = CommandLine.arguments[1]
let size = 1024
let context = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8,
    bytesPerRow: size * 4, space: CGColorSpaceCreateDeviceRGB(),
    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
context.setFillColor(CGColor(red: 0.10, green: 0.32, blue: 0.65, alpha: 1))
context.fill(CGRect(x: 0, y: 0, width: size, height: size))
context.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
context.addPath(CGPath(roundedRect: CGRect(x: 190, y: 180, width: 644, height: 640), cornerWidth: 60, cornerHeight: 60, transform: nil))
context.fillPath()
context.setFillColor(CGColor(red: 0.26, green: 0.72, blue: 0.77, alpha: 1))
context.fill(CGRect(x: 190, y: 660, width: 644, height: 90))
for row in 0..<3 { for column in 0..<3 {
    context.addPath(CGPath(roundedRect: CGRect(x: 270 + column * 170, y: 270 + row * 120, width: 120, height: 70), cornerWidth: 12, cornerHeight: 12, transform: nil))
    context.fillPath()
} }
let pixels = context.data!.assumingMemoryBound(to: UInt8.self)
precondition(pixels[2] > 100, "Background must be blue, not an empty black bitmap")
let whitePixel = (512 * size + 220) * 4
precondition(pixels[whitePixel] > 240 && pixels[whitePixel + 1] > 240, "Calendar artwork must be present")
let image = context.makeImage()!
let destination = CGImageDestinationCreateWithURL(URL(fileURLWithPath: output) as CFURL, UTType.png.identifier as CFString, 1, nil)!
CGImageDestinationAddImage(destination, image, nil)
precondition(CGImageDestinationFinalize(destination), "Failed to write app icon")
