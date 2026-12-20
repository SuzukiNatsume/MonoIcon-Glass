package io.github.suzukinatsume.monoiconglass.hook

import org.w3c.dom.Element
import org.xml.sax.SAXException
import java.io.File
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/** Translate stock draw commands into a single MAML viewport without reauthoring their expressions. */
internal object DynamicIconLayout {
    data class Layer(val id: String, val manifest: Element, val assets: Map<String, String>)
    data class Flattened(
        val manifest: Element,
        val width: Int,
        val height: Int,
        val originalWidth: Int,
        val originalHeight: Int,
        val backing: String,
        val assets: Map<String, String>,
        val clipToViewport: Set<String>,
    )
    internal val assetName = Regex("[A-Za-z0-9_+°-]+\\.png")
    private val literalColor = Regex("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")
    private val simpleId = Regex("[0-9]{1,3}")

    private fun builder() = DocumentBuilderFactory.newInstance().newDocumentBuilder().apply {
        setEntityResolver { _, _ -> throw SAXException("External MAML resources are unsupported") }
    }

    fun parse(input: InputStream): Element {
        val bytes = input.readBytes()
        // The allowed ROM manifests are plain UTF-8 XML without entity declarations.
        require(!bytes.decodeToString(throwOnInvalidSequence = true).contains("<!DOCTYPE") &&
            bytes.none { it == 0.toByte() })
        return builder().parse(bytes.inputStream()).documentElement
    }

    fun write(element: Element, output: File) {
        TransformerFactory.newInstance().newTransformer()
            .transform(DOMSource(element), StreamResult(output))
    }

    fun layers(config: Element): List<String> {
        require(config.tagName == "Config")
        val vars = config.children().single { it.tagName == "Variables" }.children()
            .associate { it.getAttribute("name") to it.getAttribute("value") }
        return (0 until 16).mapNotNull { index ->
            vars["layer$index"]?.takeUnless { vars["layer_only_quiet$index"]?.toBoolean() == true && index != 0 }
        }.also {
            require(it.isNotEmpty() && it.all(simpleId::matches) && it.distinct() == it)
        }
    }

    fun flatten(layers: List<Layer>, extraInset: Double): Flattened {
        val base = layers.first()
        val sourceWidth = base.manifest.getAttribute("width").toInt()
        val sourceHeight = base.manifest.getAttribute("height").toInt()
        require(sourceWidth in 64..1024 && sourceHeight in 64..1024 && extraInset in 0.0..1.0)
        val offsetX = ((sourceWidth - sourceWidth / (1 + 2 * extraInset)) / 2).toInt()
        val offsetY = ((sourceHeight - sourceHeight / (1 + 2 * extraInset)) / 2).toInt()
        val width = sourceWidth - 2 * offsetX
        val height = sourceHeight - 2 * offsetY
        val backdrop = base.manifest.children().single()
        require(backdrop.tagName == "Image" && !backdrop.hasAttribute("srcid"))
        val backing = requireNotNull(base.assets[backdrop.getAttribute("src")])
        val doc = builder().newDocument()
        val root = (doc.importNode(base.manifest, false) as Element).also(doc::appendChild)
        root.setAttribute("width", width.toString())
        root.setAttribute("height", height.toString())
        val updaters = layers.map { it.manifest.getAttribute("useVariableUpdater") }
            .filter(String::isNotBlank).distinct()
        if (updaters.isNotEmpty()) root.setAttribute("useVariableUpdater", updaters.joinToString(","))
        val commands = doc.createElement("ExternalCommands")
        val triggers = linkedMapOf<String, Element>()
        val assets = linkedMapOf<String, String>()
        val clipToViewport = mutableSetOf<String>()
        val globalElements = setOf("Var", "VariableBinders")
        for (layer in layers) {
            val manifest = layer.manifest
            require(manifest.tagName == "Icon" && manifest.getAttribute("width").toInt() == sourceWidth &&
                manifest.getAttribute("height").toInt() == sourceHeight &&
                manifest.getAttribute("screenWidth") == base.manifest.getAttribute("screenWidth"))
            for (element in manifest.children()) {
                if (element.tagName in globalElements) {
                    root.appendChild(doc.importNode(element, true))
                } else if (element.tagName == "ExternalCommands") {
                    for (trigger in element.children()) {
                        require(trigger.tagName == "Trigger" && trigger.hasAttribute("action"))
                        // The stock layers use the same global frame-rate triggers. Start
                        // with the commands of the earliest layer that handles the action.
                        triggers.putIfAbsent(trigger.getAttribute("action"), doc.importNode(trigger, true) as Element)
                    }
                }
            }
        }
        triggers.values.forEach(commands::appendChild)
        if (triggers.isNotEmpty()) root.appendChild(commands)
        root.appendChild(doc.createElement("Image").apply { setAttribute("src", "glass_plate.png") })
        for (layer in layers.drop(1)) {
            for (element in layer.manifest.children()) {
                if (element.tagName == "ExternalCommands" || element.tagName in globalElements) continue
                val draw = doc.importNode(element, true) as Element
                draw.setAttribute("x", offset(draw.getAttribute("x"), offsetX))
                draw.setAttribute("y", offset(draw.getAttribute("y"), offsetY))
                val centered = element.tagName == "Image" && !element.hasAttribute("srcid") &&
                    element.getAttribute("align") == "center" && element.getAttribute("alignV") == "center" &&
                    element.getAttribute("x").filterNot(Char::isWhitespace) == "$sourceWidth/2" &&
                    element.getAttribute("y").filterNot(Char::isWhitespace) == "$sourceHeight/2" &&
                    listOf("rotation", "scale", "scaleX", "scaleY", "w", "h").none(element::hasAttribute)
                rewriteArtwork(draw, layer, assets)
                if (centered) clipToViewport += draw.getAttribute("src")
                root.appendChild(draw)
            }
        }
        require(assets.isNotEmpty())
        return Flattened(root, width, height, sourceWidth, sourceHeight, backing, assets, clipToViewport)
    }

    private fun rewriteArtwork(draw: Element, layer: Layer, assets: MutableMap<String, String>) {
        when (draw.tagName) {
            // A group inherits the viewport translation. Its children keep their local positions.
            "Group" -> draw.children().forEach { rewriteArtwork(it, layer, assets) }
            "Text" -> Unit
            "Image", "ImageChars" -> {
                val src = draw.getAttribute("src")
                require(assetName.matches(src))
                val rename = "l${layer.id}_"
                draw.setAttribute("src", rename + src)
                val stem = Regex.escape(src.removeSuffix(".png"))
                val variants = when {
                    draw.tagName == "ImageChars" ->
                        layer.assets.filterKeys { Regex("${stem}_[0-9+°-]\\.png").matches(it) }
                    draw.hasAttribute("srcid") ->
                        layer.assets.filterKeys { Regex("${stem}_[0-9]+\\.png").matches(it) }
                    else -> mapOf(src to requireNotNull(layer.assets[src]))
                }
                require(variants.isNotEmpty())
                variants.forEach { (file, path) -> assets[rename + file] = path }
            }
            else -> error("Unsupported MAML element ${draw.tagName}")
        }
    }

    fun tintText(manifest: Element, ink: Int) {
        val text = manifest.getElementsByTagName("Text")
        for (index in 0 until text.length) {
            val element = text.item(index) as Element
            val color = element.getAttribute("color")
            if (!literalColor.matches(color)) continue
            val alpha = if (color.length == 9) color.substring(1, 3) else ""
            val rgb = (ink and 0xffffff).toString(16).padStart(6, '0')
            element.setAttribute("color", "#$alpha$rgb")
        }
    }

    private fun offset(expression: String, origin: Int) =
        if (origin == 0) expression else "(${expression.ifBlank { "0" }})-$origin"

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
}
