import XCTest
@testable import OnePieceTCG

final class OnePieceTCGTests: XCTestCase {
    func testRootTabViewInstantiates() throws {
        _ = RootTabView()
    }

    func testPlaceholderScreensInstantiate() throws {
        _ = BrowseView()
        _ = DecksView()
        _ = CollectionView()
        _ = StatsView()
        _ = SettingsView()
    }
}
