package io.github.suzukinatsume.monoiconglass.hook

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.w3c.dom.Element

class DynamicIconLayoutTest {
    private fun parse(xml: String) = DynamicIconLayout.parse(xml.byteInputStream())

    @Test fun viewportAndAnimationExpressionsComeFromRomLayers() {
        val config = parse("""
            <Config><Variables>
                <Variable name="layer0" value="4"/>
                <Variable name="layer1" value="9"/>
                <Variable name="layer2" value="2"/>
                <Variable name="layer_only_quiet2" value="true"/>
            </Variables></Config>
        """.trimIndent())
        assertEquals(listOf("4", "9"), DynamicIconLayout.layers(config))
        val backing = DynamicIconLayout.Layer("4",
            parse("""<Icon width="300" height="360" screenWidth="900"><Image src="field.png"/></Icon>"""),
            mapOf("field.png" to "base/field.png"))
        val artwork = DynamicIconLayout.Layer("9", parse("""
            <Icon width="300" height="360" screenWidth="900" useVariableUpdater="DateTime.Minute">
                <ExternalCommands><Trigger action="resume"><FrameRateCommand rate="7"/></Trigger></ExternalCommands>
                <Image x="150" y="180" src="piece.png" pivotX="8" rotation="#minute*6"/>
                <Image x="151" y="190+12" src="count.png" srcid="#date"/>
                <Text x="150" y="55" size="39" fontFamily="rom-font" textExp="formatDate('E',#time_sys)"/>
            </Icon>
        """.trimIndent()), mapOf("piece.png" to "moving/piece.png", "count_5.png" to "moving/count_5.png"))
        val result = DynamicIconLayout.flatten(listOf(backing, artwork), .25)
        val root = result.manifest
        assertEquals(200, result.width)
        assertEquals(240, result.height)
        assertEquals("DateTime.Minute", root.getAttribute("useVariableUpdater"))
        assertEquals("7", (root.getElementsByTagName("FrameRateCommand").item(0) as Element).getAttribute("rate"))
        val hands = root.getElementsByTagName("Image").item(1) as Element
        assertEquals("(150)-50", hands.getAttribute("x"))
        assertEquals("(180)-60", hands.getAttribute("y"))
        assertEquals("#minute*6", hands.getAttribute("rotation"))
        assertEquals("8", hands.getAttribute("pivotX"))
        assertEquals("l9_piece.png", hands.getAttribute("src"))
        assertEquals("#date", (root.getElementsByTagName("Image").item(2) as Element).getAttribute("srcid"))
        assertEquals("rom-font", (root.getElementsByTagName("Text").item(0) as Element).getAttribute("fontFamily"))
        assertEquals("moving/count_5.png", result.assets.getValue("l9_count_5.png"))
        assertFalse(result.assets.values.any { it == "base/field.png" })
    }
    @Test fun glassTextTintPreservesSourceAlphaAndLeavesDynamicColorsToRom() {
        val root = parse("""<Icon><Text color="#3482FF"/><Text color="#803482FF"/><Text color="@themeColor"/></Icon>""")
        DynamicIconLayout.tintText(root, 0xdef1f7)
        val text = root.getElementsByTagName("Text")
        assertEquals("#def1f7", (text.item(0) as Element).getAttribute("color"))
        assertEquals("#80def1f7", (text.item(1) as Element).getAttribute("color"))
        assertEquals("@themeColor", (text.item(2) as Element).getAttribute("color"))
    }
    @Test fun weatherKeepsBindersAndCharacterAssetsWithOnlyOneViewportTranslation() {
        val base = DynamicIconLayout.Layer("0",
            parse("""<Icon width="351" height="351" screenWidth="1080"><Image src="plate.png"/></Icon>"""),
            mapOf("plate.png" to "base/plate.png"))
        val weather = DynamicIconLayout.Layer("1", parse("""
            <Icon width="351" height="351" screenWidth="1080" useVariableUpdater="DateTime.Minute">
                <Var name="last_weather_update" expression="0"/>
                <VariableBinders>
                    <ContentProviderBinder name="weather" uri="content://weather/actualWeatherData/4" columns="temperature">
                        <Variable name="temperature" column="temperature"/>
                    </ContentProviderBinder>
                    <BroadcastBinder name="refresh" action="android.intent.action.PACKAGE_DATA_CLEARED"/>
                </VariableBinders>
                <ExternalCommands><Trigger action="init,resume"><BinderCommand name="weather" command="refresh"/></Trigger></ExternalCommands>
                <Image x="351 / 2" y="351 / 2" align="center" alignV="center" src="cloud.png"/>
                <Group visibility="#hasweather">
                    <ImageChars x="91" y="73" src="temperature.png" string="#temperature + '°'"/>
                </Group>
            </Icon>
        """.trimIndent()), listOf("cloud.png", "temperature_0.png", "temperature_-.png", "temperature_°.png")
            .associateWith { "weather/$it" })

        val layout = DynamicIconLayout.flatten(listOf(base, weather), .25)
        val root = layout.manifest
        assertEquals(235, layout.width)
        assertEquals("content://weather/actualWeatherData/4",
            (root.getElementsByTagName("ContentProviderBinder").item(0) as Element).getAttribute("uri"))
        assertEquals("refresh", (root.getElementsByTagName("BinderCommand").item(0) as Element).getAttribute("command"))
        val group = root.getElementsByTagName("Group").item(0) as Element
        assertEquals("(0)-58", group.getAttribute("x"))
        assertEquals("#hasweather", group.getAttribute("visibility"))
        val chars = group.getElementsByTagName("ImageChars").item(0) as Element
        assertEquals("91", chars.getAttribute("x"))
        assertEquals("#temperature + '°'", chars.getAttribute("string"))
        assertEquals("l1_temperature.png", chars.getAttribute("src"))
        assertEquals("weather/temperature_-.png", layout.assets["l1_temperature_-.png"])
        assertEquals("weather/temperature_°.png", layout.assets["l1_temperature_°.png"])
        assertEquals(setOf("l1_cloud.png"), layout.clipToViewport)
    }

    @Test fun viewportClipsSourceWithoutIntroducingOpaquePixels() {
        val source = IntArray(16) { 0x88445566.toInt() }
        HyperOs4DynamicIcons.clipCenteredArtwork(source, 4, 4,
            intArrayOf(0, 0x80000000.toInt(), 0xff000000.toInt(), 0xff000000.toInt()), 2, 2)
        assertEquals(0, source[0])
        assertEquals(0, source[5])
        assertEquals(0x44445566, source[6])
        assertEquals(0x88445566.toInt(), source[9])
    }
}
