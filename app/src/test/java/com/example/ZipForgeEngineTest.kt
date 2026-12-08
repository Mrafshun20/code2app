package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.TargetPackager
import com.example.data.ZipAnalyzer
import com.example.model.BuildConfigOptions
import com.example.model.DetectedProjectType
import com.example.model.TargetPlatform
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ZipForgeEngineTest {

    @Test
    fun `analyze web zip and package ios pwa bundle`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("my-web-app/index.html"))
            zos.write("<html><head><title>Solar Calc</title></head><body><h1>Hi</h1></body></html>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("my-web-app/app.js"))
            zos.write("console.log('ready');".toByteArray())
            zos.closeEntry()
        }

        val analyzer = ZipAnalyzer(context)
        val analysis = analyzer.analyzeStream(ByteArrayInputStream(baos.toByteArray()), "solar.zip")

        assertEquals(DetectedProjectType.WEB_STATIC, analysis.detectedType)
        assertEquals("Solar Calc", analysis.detectedAppName)
        assertTrue(analysis.hasIndexHtml)
        assertEquals(2, analysis.totalFiles)

        val packager = TargetPackager(context)
        val result = packager.packageProject(
            analysis = analysis,
            config = BuildConfigOptions(
                appName = "Solar Calc",
                packageId = "com.zipforge.solarcalc",
                targetPlatform = TargetPlatform.IOS_WEB_APP
            ),
            onLog = {}
        )

        val outZip = File(result.artifact.filePath)
        assertTrue(outZip.exists())

        val packagedEntries = mutableSetOf<String>()
        ZipInputStream(outZip.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                packagedEntries.add(entry.name)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        assertTrue(packagedEntries.contains("index.html"))
        assertTrue(packagedEntries.contains("manifest.webmanifest"))
        assertTrue(packagedEntries.contains("sw.js"))
        assertTrue(packagedEntries.contains("apple-touch-icon.png"))
    }

    @Test(expected = SecurityException::class)
    fun `reject zip slip path traversal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }
        ZipAnalyzer(context).analyzeStream(ByteArrayInputStream(baos.toByteArray()), "bad.zip")
    }
}
