import XCTest
@testable import BGLocationPlugin

class BGLocationPluginTests: XCTestCase {
    func testJsName() {
        XCTAssertEqual(BGLocationPlugin().jsName, "BGLocation")
    }
}
