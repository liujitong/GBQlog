package xyz.mlxkj.gbqlog.admin.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {

    @Test
    fun updateInfoReadsGitReleaseApkAsset() {
        val info = UpdateInfo(
            ok = true,
            current = "1.80.1",
            latest = "1.80.2",
            source = "github",
            apkUrl = "https://github.com/liujitong/GBQlog/releases/download/v1.80.2/gbqlog-android-1.80.2.apk",
            apkName = "gbqlog-android-1.80.2.apk",
            apkSize = 12_345_678,
            updateAvailable = true
        )
        assertTrue(info.hasUpdate)
        assertTrue(info.hasApk)
        assertEquals("GitHub", info.sourceLabel)

        val noApk = info.copy(apkUrl = null)
        assertFalse(noApk.hasApk)
        assertFalse(info.copy(updateAvailable = false).hasUpdate)
        assertEquals("Gitee", info.copy(source = "gitee").sourceLabel)
    }

    @Test
    fun updateFormatPrintsTransferDetails() {
        assertEquals("512 B", UpdateFormat.bytes(512))
        assertEquals("2.0 KB", UpdateFormat.bytes(2048))
        assertEquals("12.0 MB", UpdateFormat.bytes(12L * 1024 * 1024))
        assertEquals("2.0 MB/s", UpdateFormat.speed(2 * 1024 * 1024))
        assertEquals("", UpdateFormat.speed(0))
        assertEquals("45 秒", UpdateFormat.eta(45))
        assertEquals("2 分 5 秒", UpdateFormat.eta(125))
        assertEquals("", UpdateFormat.eta(-1))
    }

    @Test
    fun updateProgressDefaultsToUnknownTransfer() {
        val p = UpdateDownloadProgress(stage = "download", operation = "正在下载", percent = 42)
        assertEquals(0L, p.totalBytes)
        assertEquals(-1L, p.etaSeconds)
        assertEquals(42, p.percent)
    }
}