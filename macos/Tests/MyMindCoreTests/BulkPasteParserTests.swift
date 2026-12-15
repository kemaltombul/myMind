import XCTest
@testable import MyMindCore

final class BulkPasteParserTests: XCTestCase {
    func testByLineTrimsAndSkipsBlankLines() {
        let raw = "  First line  \r\n\n   \t  \nYoluna baş koy\r\n\n  Last line \n"
        let parsed = BulkPasteParser.parse(raw, mode: .byLine)

        XCTAssertEqual(parsed, [
            "First line",
            "Yoluna baş koy",
            "Last line"
        ])
    }

    func testByBlankLinePreservesMultiLineLyrics() {
        let raw = """
          First verse line 1  
          First verse line 2  

           
        Küçük yolların kahramanı\r
        büyük yolların şaklabanı\r\n\r\n
        Final single line
        """

        let parsed = BulkPasteParser.parse(raw, mode: .byBlankLine)

        XCTAssertEqual(parsed, [
            "First verse line 1\nFirst verse line 2",
            "Küçük yolların kahramanı\nbüyük yolların şaklabanı",
            "Final single line"
        ])
    }

    func testEmptyInputReturnsEmptyArray() {
        XCTAssertEqual(BulkPasteParser.parse("   \n\t\n  ", mode: .byLine), [])
        XCTAssertEqual(BulkPasteParser.parse("   \n\n\t  ", mode: .byBlankLine), [])
    }
}
