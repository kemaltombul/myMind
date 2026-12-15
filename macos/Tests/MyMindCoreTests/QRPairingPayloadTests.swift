import CoreGraphics
import CoreImage
import XCTest
@testable import MyMindCore

final class QRPairingPayloadTests: XCTestCase {
    func testRoundTripEncodeDecodeAndGeneratesNonEmptyQRImage() throws {
        let payload = QRPairingPayload(
            v: 1,
            token: "ghp_exampleToken123456",
            gistId: "0123456789abcdef0123456789abcdef"
        )

        let rawJSON = try payload.encode()

        let jsonData = Data(rawJSON.utf8)
        let rawObject = try XCTUnwrap(
            try JSONSerialization.jsonObject(with: jsonData) as? [String: Any]
        )
        XCTAssertEqual(Set(rawObject.keys), Set(["v", "token", "gistId"]))
        XCTAssertEqual(rawObject["v"] as? Int, 1)
        XCTAssertEqual(rawObject["token"] as? String, payload.token)
        XCTAssertEqual(rawObject["gistId"] as? String, payload.gistId)

        let decoded = try QRPairingPayload.decode(rawJSON)
        XCTAssertEqual(decoded, payload)

        let qrImage = try XCTUnwrap(payload.renderQRImage(size: 240))
        XCTAssertEqual(qrImage.width, 240)
        XCTAssertEqual(qrImage.height, 240)

        let ciImage = CIImage(cgImage: qrImage)
        let detector = try XCTUnwrap(
            CIDetector(
                ofType: CIDetectorTypeQRCode,
                context: CIContext(),
                options: [CIDetectorAccuracy: CIDetectorAccuracyHigh]
            )
        )
        let features = detector.features(in: ciImage).compactMap { $0 as? CIQRCodeFeature }
        let scannedStrings = features.compactMap(\.messageString)
        XCTAssertTrue(scannedStrings.contains(rawJSON), "Generated QR image did not scan back to expected JSON")

        XCTAssertNil(payload.renderQRImage(size: 0))
        XCTAssertNil(payload.renderQRImage(size: -100))
        XCTAssertNil(payload.renderQRImage(size: .nan))
        XCTAssertNil(payload.renderQRImage(size: .infinity))
    }

    func testDecodeRejectsInvalidJsonOrUnsupportedVersion() {
        let invalidPayloads = [
            "",
            "not json at all",
            "[]",
            "{\"v\":1,\"token\":\"ghp_only_token\"}",
            "{\"v\":1,\"gistId\":\"gist-only\"}",
            "{\"v\":0,\"token\":\"ghp_abc\",\"gistId\":\"gist-1\"}",
            "{\"v\":2,\"token\":\"ghp_abc\",\"gistId\":\"gist-1\"}",
            "{\"v\":1,\"token\":\"\",\"gistId\":\"gist-1\"}",
            "{\"v\":1,\"token\":\"   \\n \",\"gistId\":\"gist-1\"}",
            "{\"v\":1,\"token\":\"ghp_abc\",\"gistId\":\"\"}",
            "{\"v\":1,\"token\":\"ghp_abc\",\"gistId\":\"   \"}"
        ]

        for raw in invalidPayloads {
            XCTAssertThrowsError(
                try QRPairingPayload.decode(raw),
                "Expected decode failure for payload: \(raw)"
            )
        }

        XCTAssertThrowsError(try QRPairingPayload(v: 2, token: "ghp_abc", gistId: "gist-1").encode())
        XCTAssertThrowsError(try QRPairingPayload(v: 1, token: "   ", gistId: "gist-1").encode())
        XCTAssertThrowsError(try QRPairingPayload(v: 1, token: "ghp_abc", gistId: "").encode())
    }
}
