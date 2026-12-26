package org.happycode.karoo.lupinepiko

import io.kotest.core.spec.style.ShouldSpec
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.happycode.karoo.lupinepiko.extension.LupinePikoExtension
import org.w3c.dom.Element
import java.io.File
import java.nio.ByteBuffer
import javax.xml.parsers.DocumentBuilderFactory

class StoreMetadataTest : ShouldSpec({

    val projectRoot = File(requireNotNull(System.getProperty("project.rootDir")) {
        "System property project.rootDir must be configured in testOptions"
    })

    fun parseXml(relativePath: String): Element = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(File(projectRoot, relativePath))
        .documentElement

    fun assertIsValidPng(file: File, expectedWidth: Int, expectedHeight: Int) {
        file.exists().shouldBeTrue()
        val header = file.inputStream().use { stream ->
            ByteArray(24).also { buffer ->
                val bytesRead = stream.read(buffer)
                bytesRead shouldBe 24
            }
        }
        val pngSignature = byteArrayOf(
            0x89.toByte(),
            0x50,
            0x4E,
            0x47,
            0x0D,
            0x0A,
            0x1A,
            0x0A
        )
        header.sliceArray(0 until 8).contentEquals(pngSignature).shouldBeTrue()
        val dimensions = ByteBuffer.wrap(header)
        dimensions.getInt(16) shouldBe expectedWidth
        dimensions.getInt(20) shouldBe expectedHeight
    }

    should("declare karoo manifest url metadata in AndroidManifest") {
        // given
        val manifestRoot = parseXml("app/src/main/AndroidManifest.xml")
        val applicationElement = manifestRoot.getElementsByTagName("application").item(0) as Element
        val metaDataNodes = applicationElement.getElementsByTagName("meta-data")

        // when
        val manifestMetadata = (0 until metaDataNodes.length)
            .map { metaDataNodes.item(it) as Element }
            .firstOrNull {
                it.getAttributeNS("http://schemas.android.com/apk/res/android", "name") ==
                    "io.hammerhead.karooext.MANIFEST_URL"
            }

        // then
        manifestMetadata.shouldNotBeNull()
        manifestMetadata.getAttributeNS("http://schemas.android.com/apk/res/android", "value") shouldBe
            "https://github.com/fezu54/karoo-lupine-piko/releases/latest/download/manifest.json"
    }

    should("reference custom lupine extension icon drawable in extension_info xml") {
        // given
        val extensionInfo = parseXml("app/src/main/res/xml/extension_info.xml")
        val vectorDrawable = File(projectRoot, "app/src/main/res/drawable/ic_launcher_foreground.xml")

        // when
        val iconReference = extensionInfo.getAttribute("icon")

        // then
        iconReference shouldBe "@drawable/ic_launcher_foreground"
        vectorDrawable.exists().shouldBeTrue()
    }

    should("declare every light action as bonus action in extension_info xml") {
        // given
        val bonusActions = parseXml("app/src/main/res/xml/extension_info.xml")
            .getElementsByTagName("BonusAction")

        // when
        val actionIds = (0 until bonusActions.length)
            .map { (bonusActions.item(it) as Element).getAttribute("actionId") }

        // then
        actionIds shouldContainExactlyInAnyOrder listOf(
            LupinePikoExtension.ACTION_TOGGLE_DIM,
            LupinePikoExtension.ACTION_CYCLE_MODE,
            LupinePikoExtension.ACTION_TOGGLE_POWER,
        )
    }

    should("include store icon and all five expected karoo screenshots in docs images") {
        // given
        val storeIcon = File(projectRoot, "docs/images/karoo-lupine-piko.png")
        val expectedScreenshots = listOf(
            "datafields_ride.png",
            "datafields_high_beam.png",
            "cockpit_main.png",
            "cockpit_settings.png",
            "cockpit_modes.png"
        ).map { File(projectRoot, "docs/images/$it") }

        // when / then
        assertIsValidPng(storeIcon, expectedWidth = 512, expectedHeight = 512)
        expectedScreenshots.forEach { screenshot ->
            assertIsValidPng(screenshot, expectedWidth = 480, expectedHeight = 800)
        }
    }

    should("configure ci workflow to test buildSrc and generate validate and publish manifest and store assets") {
        // given
        val workflowText = File(projectRoot, ".github/workflows/ci.yml").readText()
        val workflowLines = workflowText.lines().map { it.trim() }
        val expectedAssets = listOf(
            "app/build/outputs/apk/release/app-release.apk",
            "app/build/outputs/manifest/manifest.json",
            "docs/images/karoo-lupine-piko.png",
            "docs/images/datafields_ride.png",
            "docs/images/datafields_high_beam.png",
            "docs/images/cockpit_main.png",
            "docs/images/cockpit_settings.png",
            "docs/images/cockpit_modes.png"
        )

        // when / then
        workflowText shouldContain ":buildSrc:test"
        workflowText shouldContain ":app:testDebugUnitTest"
        workflowText shouldContain ":app:generateManifest"
        workflowText shouldContain "make_latest: true"
        expectedAssets.forEach { assetPath ->
            workflowLines shouldContain assetPath
        }
    }
})
