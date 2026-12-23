import XCTest
import Shared

/// Runs inside the Cardwise app (hosted tests), so the real iOS Keychain is available.
/// Plain Kotlin/Native simulator tests have no Keychain access (errSecNotAvailable).
final class IosTokenStoreTests: XCTestCase {

    private let store = IosTokenStore(service: "cardwise.tokens.test")

    override func setUp() {
        super.setUp()
        store.clear()
    }

    override func tearDown() {
        store.clear()
        super.tearDown()
    }

    func testLoadReturnsNilWhenNothingIsStored() {
        XCTAssertNil(store.load())
    }

    func testSaveThenLoadReturnsSameTokens() {
        let tokens = Tokens(accessToken: "access-1", refreshToken: "refresh-1")
        store.save(tokens: tokens)
        XCTAssertEqual(store.load(), tokens)
    }

    func testSaveOverwritesPreviousTokens() {
        store.save(tokens: Tokens(accessToken: "access-1", refreshToken: "refresh-1"))
        let newer = Tokens(accessToken: "access-2", refreshToken: "refresh-2")
        store.save(tokens: newer)
        XCTAssertEqual(store.load(), newer)
    }

    func testClearRemovesTokens() {
        store.save(tokens: Tokens(accessToken: "access-1", refreshToken: "refresh-1"))
        store.clear()
        XCTAssertNil(store.load())
    }

    func testClearWithoutStoredTokensDoesNotFail() {
        store.clear()
        XCTAssertNil(store.load())
    }

    func testHandlesLongAndNonAsciiValues() {
        let tokens = Tokens(
            accessToken: String(repeating: "ä€😀", count: 500),
            refreshToken: String(repeating: "x", count: 4096)
        )
        store.save(tokens: tokens)
        XCTAssertEqual(store.load(), tokens)
    }

    func testPersistsAcrossInstances() {
        let tokens = Tokens(accessToken: "access-1", refreshToken: "refresh-1")
        store.save(tokens: tokens)
        XCTAssertEqual(IosTokenStore(service: "cardwise.tokens.test").load(), tokens)
    }

    func testStoresAreIsolatedByService() {
        store.save(tokens: Tokens(accessToken: "access-1", refreshToken: "refresh-1"))
        let other = IosTokenStore(service: "cardwise.tokens.test.other")
        defer { other.clear() }
        XCTAssertNil(other.load())
    }
}
