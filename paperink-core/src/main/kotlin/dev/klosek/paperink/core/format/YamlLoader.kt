package dev.klosek.paperink.core.format

import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.events.CollectionStartEvent
import org.yaml.snakeyaml.events.Event
import org.yaml.snakeyaml.events.MappingStartEvent
import org.yaml.snakeyaml.events.ScalarEvent
import org.yaml.snakeyaml.nodes.Node
import org.yaml.snakeyaml.nodes.NodeId
import org.yaml.snakeyaml.nodes.ScalarNode
import org.yaml.snakeyaml.nodes.Tag
import org.yaml.snakeyaml.parser.Parser
import org.yaml.snakeyaml.parser.ParserImpl
import org.yaml.snakeyaml.reader.StreamReader
import org.yaml.snakeyaml.representer.Representer
import org.yaml.snakeyaml.resolver.Resolver
import java.io.StringReader
import org.yaml.snakeyaml.Yaml as SnakeYaml

// Dates stay Strings, so a String field can hold 2024-01-01 and a LocalDate serializer parses it itself.
private class DatesAsStringsResolver : Resolver() {
    override fun resolve(kind: NodeId, value: String?, implicit: Boolean): Tag {
        val tag = super.resolve(kind, value, implicit)
        return if (tag == Tag.TIMESTAMP) Tag.STR else tag
    }
}

// SafeConstructor's own constructors for int, float, bool and null, so a scalar comes out as in a full load.
private class ScalarConstructor(options: LoaderOptions) : SafeConstructor(options) {
    fun construct(node: ScalarNode): Any? = getConstructor(node).construct(node)
}

// Marks a document that only SnakeYaml.load reads. Not an error, so it has no stack trace.
private class NeedsFullLoad : RuntimeException(null, null, false, false)

/**
 * Loads YAML as SnakeYaml.load does, but builds maps, lists and scalars straight from the parser's events. Skipping
 * SnakeYAML's node graph and its constructor's bookkeeping saves about a third of a load. Aliases, merge keys,
 * explicit tags, keys that are not scalars, duplicate keys and invalid documents go through SnakeYaml.load, so the
 * result or the error is always SnakeYAML's own. Not thread-safe.
 */
internal class YamlLoader {
    private val options = LoaderOptions()
    private val resolver = DatesAsStringsResolver()
    private val scalars = ScalarConstructor(options)
    private val snakeYaml = SnakeYaml(SafeConstructor(options), Representer(DumperOptions()), DumperOptions(), options, resolver)

    fun load(text: String): Any? =
        try {
            loadPlainData(text)
        } catch (e: RuntimeException) {
            snakeYaml.load(text)
        }

    /** The node tree of [text], which knows where each key and value is. */
    fun compose(text: String): Node? = snakeYaml.compose(StringReader(text))

    /** Reads [text] without SnakeYaml.load, or throws for a document that needs it. */
    fun loadPlainData(text: String): Any? {
        val parser = ParserImpl(StreamReader(text), options)
        skip(parser, Event.ID.StreamStart)
        if (parser.checkEvent(Event.ID.StreamEnd)) return null
        skip(parser, Event.ID.DocumentStart)
        val root = readNode(parser, depth = 0)
        skip(parser, Event.ID.DocumentEnd)
        // Anything but the end here is a second document, which SnakeYaml.load rejects.
        skip(parser, Event.ID.StreamEnd)
        return root
    }

    private fun skip(parser: Parser, id: Event.ID) {
        if (!parser.checkEvent(id)) throw NeedsFullLoad()
        parser.event
    }

    private fun readNode(parser: Parser, depth: Int): Any? {
        if (depth > options.nestingDepthLimit) throw NeedsFullLoad()
        val event = parser.event
        val tag = when (event) {
            is ScalarEvent -> event.tag
            is CollectionStartEvent -> event.tag
            else -> throw NeedsFullLoad() // an alias
        }
        // "!" asks for the same resolution as no tag; any other tag (!!set, !!binary, a custom one) needs SnakeYaml.load.
        if (tag != null && tag != "!") throw NeedsFullLoad()
        return when (event) {
            is ScalarEvent -> readScalar(event)
            is MappingStartEvent -> readMapping(parser, depth)
            else -> readSequence(parser, depth)
        }
    }

    private fun readScalar(event: ScalarEvent): Any? =
        when (val tag = resolver.resolve(NodeId.scalar, event.value, event.implicit.canOmitTagInPlainScalar())) {
            Tag.STR -> event.value
            Tag.MERGE -> throw NeedsFullLoad()
            else -> scalars.construct(ScalarNode(tag, event.value, event.startMark, event.endMark, event.scalarStyle))
        }

    private fun readMapping(parser: Parser, depth: Int): Map<Any?, Any?> {
        val map = LinkedHashMap<Any?, Any?>()
        while (!parser.checkEvent(Event.ID.MappingEnd)) {
            if (!parser.checkEvent(Event.ID.Scalar)) throw NeedsFullLoad()
            val key = readNode(parser, depth + 1)
            val value = readNode(parser, depth + 1)
            // SnakeYaml.load keeps the last of duplicate keys, in its own place, and logs a warning.
            if (key in map) throw NeedsFullLoad()
            map[key] = value
        }
        parser.event
        return map
    }

    private fun readSequence(parser: Parser, depth: Int): List<Any?> {
        val list = ArrayList<Any?>()
        while (!parser.checkEvent(Event.ID.SequenceEnd)) list.add(readNode(parser, depth + 1))
        parser.event
        return list
    }
}
