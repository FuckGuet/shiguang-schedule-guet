package com.xingheyuzhuan.shiguangschedule.data.guet

/** Restrict the independent classroom WebView to observed, read-only school endpoints. */
object GuetClassroomPolicy {
    const val URL = "https://bkjwtest.guet.edu.cn/student/for-std/room-free"
    private const val HOST = "bkjwtest.guet.edu.cn"
    private val pagePaths = setOf(
        "/student/for-std/room-free",
        "/student/login", 
        "/student/ws/room/get-buildings",
        "/student/ws/room/get-rooms",
        "/student/ws/room-borrow/free-list"
    )
    private val casPrefixes = listOf("/authserver/")
    private val resourceExtensions = Regex(".*\\.(?:js|css|png|jpg|jpeg|gif|svg|woff|woff2|ttf|ico)$")

    fun allows(url: String, method: String, mainFrame: Boolean): Boolean {
        if (method != "GET") return false
        val match = Regex("^https://([^/:?#]+)(?::443)?(/[^?#]*)(?:\\?[^#]*)?(?:#.*)?$").matchEntire(url) ?: return false
        if (!match.groupValues[1].equals(HOST, ignoreCase = true)) return false
        val path = match.groupValues[2]
        if (path.contains('%') || path.contains('\\') || path.split('/').any { it == "." || it == ".." }) return false
        if (path in pagePaths || casPrefixes.any(path::startsWith)) return true
        return !mainFrame && (path.startsWith("/static/") || path.startsWith("/webjars/") || path.startsWith("/assets/") ||
            path.startsWith("/authserver/")) && resourceExtensions.matches(path)
    }
}
