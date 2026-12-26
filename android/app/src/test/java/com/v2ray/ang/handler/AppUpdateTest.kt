package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AppUpdateTest {
    private val sum = "a".repeat(64)

    private fun asset(name: String) =
        """{"name":"$name","size":9,"digest":"sha256:$sum","browser_download_url":"https://github.com/x/$name"}"""

    @Test
    fun picksTheFileForThePhone() {
        val json = """{"tag_name":"Neko_v2ray_1.0.9","body":"# New\r\n- **Fast** [site](https://a.b)","html_url":"https://github.com/x","assets":[
            ${asset("Windows_Neko_v2ray_1.0.9_setup.exe")},${asset("Android_Neko_v2ray_1.0.9_universal.apk")},${asset("Android_Neko_v2ray_1.0.9_arm64-v8a.apk")}]}"""
        val release = AppUpdate.parse(json, listOf("arm64-v8a", "armeabi-v7a"))!!
        assertEquals("1.0.9", release.version)
        assertEquals("New\n• Fast site", release.notes)
        assertEquals(AppUpdate.Apk("https://github.com/x/Android_Neko_v2ray_1.0.9_arm64-v8a.apk", 9, sum), release.apk)
        assertTrue(AppUpdate.parse(json, listOf("x86_64"))!!.apk!!.url.endsWith("universal.apk"))
    }

    @Test
    fun aReleaseWithoutUsableFileStillShowsItsPage() {
        val release = AppUpdate.parse("""{"tag_name":"Neko_v2ray","name":"v1.1","html_url":"https://github.com/x","assets":[]}""", listOf("x86"))!!
        assertEquals("1.1", release.version)
        assertNull(release.apk)
        assertNull(AppUpdate.parse("<html>", listOf("x86")))
        assertNull(AppUpdate.parse("""{"message":"API rate limit exceeded for 1.2.3.4"}""", listOf("x86")))
    }

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(AppUpdate.isNewer("1.0.10", "1.0.9"))
        assertTrue(AppUpdate.isNewer("1.1", "1.0.9"))
        assertFalse(AppUpdate.isNewer("1.0.8", "1.0.8"))
        assertFalse(AppUpdate.isNewer("1.0", "1.0.1"))
    }
}
