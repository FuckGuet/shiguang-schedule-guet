package com.xingheyuzhuan.shiguangschedule.tool

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuetInAppUpdaterPolicyTest {

    @Test
    fun allowsOnlyOfficialRepoReleaseApkUrls() {
        val valid = "https://github.com/FuckGuet/shiguang-schedule-guet/releases/download/v2.2.0-guet.56/shiguangschedule-v2.2.0-guet.56-android-universal-release.apk"
        assertTrue(GuetInAppUpdaterPolicy.isAllowedApkUrl(valid))
        assertEquals(valid, GuetInAppUpdaterPolicy.buildDownloadUrl(valid, useMirror = false))
        assertEquals("https://gh-proxy.com/$valid", GuetInAppUpdaterPolicy.buildDownloadUrl(valid, useMirror = true))

        assertFalse(GuetInAppUpdaterPolicy.isAllowedApkUrl("https://github.com/OtherOrg/repo/releases/download/v1/app.apk"))
        assertFalse(GuetInAppUpdaterPolicy.isAllowedApkUrl("http://github.com/FuckGuet/shiguang-schedule-guet/releases/download/v1/app.apk"))
        assertFalse(GuetInAppUpdaterPolicy.isAllowedApkUrl("https://github.com/FuckGuet/shiguang-schedule-guet/releases/download/v1/app.zip"))
        assertFalse(GuetInAppUpdaterPolicy.isAllowedApkUrl("https://github.com/FuckGuet/shiguang-schedule-guet/releases/download/../evil.apk"))
        assertNull(GuetInAppUpdaterPolicy.buildDownloadUrl("https://evil.example.com/a.apk", useMirror = true))
    }

    @Test
    fun extractsExpectedSha256FromReleaseNotes() {
        val hash = "0616E17E52997B1E4A1509DFF242C8BD047529B44FB8DEFF3C60BFAE5D691264"
        val notes = """
            ## 拾光课程表 GUET 专版 v2.2.0-guet.55
            **APK SHA-256**：`$hash`
        """.trimIndent()
        assertEquals(hash.lowercase(), GuetInAppUpdaterPolicy.extractExpectedSha256(notes))
        assertNull(GuetInAppUpdaterPolicy.extractExpectedSha256("无哈希说明"))
    }
}
