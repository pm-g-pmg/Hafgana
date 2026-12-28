package il.hafgana.app

/** Robolectric uses this in place of [App]. Tests never talk to the real server; those that need one set it themselves. */
class TestApp : App() {
    init { standardServer = "" }
}
