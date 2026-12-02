@file:Suppress("UnstableApiUsage")

package dev.klosek.paperink.bukkit

import dev.klosek.paperink.core.serialization.TypeSerializer
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Bukkit
import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.inventory.ItemFlag
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.Damageable
import org.bukkit.inventory.meta.ItemMeta
import org.bukkit.inventory.meta.LeatherArmorMeta
import org.bukkit.util.Vector

@Suppress("unused")
object LocationSerializer : TypeSerializer<Location> {
    override fun serialize(value: Location): Any = buildMap {
        put("world", value.world?.name.orEmpty())
        put("x", value.x)
        put("y", value.y)
        put("z", value.z)

        if (value.pitch != 0f) put("pitch", value.pitch.toDouble())
        if (value.yaw != 0f) put("yaw", value.yaw.toDouble())
    }

    override fun deserialize(raw: Any): Location {
        val map = raw.requireMap("Location")
        val world = map["world"]?.toString()
            ?.takeIf { it.isNotEmpty() }
            ?.let { Bukkit.getWorld(it) }

        return Location(
            world,
            map.double("x"),
            map.double("y"),
            map.double("z"),
            map.float("yaw"),
            map.float("pitch")
        )
    }
}

@Suppress("unused")
object VectorSerializer : TypeSerializer<Vector> {

    override fun serialize(value: Vector): Any = mapOf(
        "x" to value.x,
        "y" to value.y,
        "z" to value.z
    )

    override fun deserialize(raw: Any): Vector {
        val map = raw.requireMap("Vector")

        return Vector(
            map.double("x"),
            map.double("y"),
            map.double("z")
        )
    }
}

object ColorSerializer : TypeSerializer<Color> {

    override fun serialize(value: Color): String =
        "#%06X".format(value.asRGB())

    override fun deserialize(raw: Any): Color = when (raw) {
        is String -> {
            val hex = raw.removePrefix("#")

            require(hex.length == 6) {
                "Invalid hex color: '$raw'. Expected #RRGGBB"
            }

            Color.fromRGB(hex.toInt(16))
        }

        is Map<*, *> -> Color.fromRGB(
            raw.int("red"),
            raw.int("green"),
            raw.int("blue")
        )

        else -> throw IllegalArgumentException(
            "Expected hex string or RGB map for Color, got: ${raw::class.simpleName}"
        )
    }
}

@Suppress("unused")
object ItemStackSerializer : TypeSerializer<ItemStack> {

    private val miniMessage = MiniMessage.miniMessage()

    private val enchantmentRegistry
        get() = RegistryAccess.registryAccess()
            .getRegistry(RegistryKey.ENCHANTMENT)

    override fun serialize(value: ItemStack): Any = buildMap {
        put("type", value.type.name)

        if (value.amount != 1) {
            put("amount", value.amount)
        }

        value.itemMeta?.let { serializeMeta(it, this) }
    }

    override fun deserialize(raw: Any): ItemStack {
        val map = raw.requireMap("ItemStack")

        val type = requireNotNull(map["type"]?.toString()) {
            "ItemStack requires 'type' field"
        }

        val material = requireNotNull(Material.matchMaterial(type)) {
            "Unknown material: '$type'"
        }

        return ItemStack(material, map.int("amount", 1)).apply {
            editMeta { deserializeMeta(it, map) }
        }
    }

    private fun serializeMeta(
        meta: ItemMeta,
        map: MutableMap<String, Any>
    ) {
        meta.customName()?.let {
            map["displayName"] = miniMessage.serialize(it)
        }

        meta.lore()?.takeIf { it.isNotEmpty() }?.let { lore ->
            map["lore"] = lore.map { miniMessage.serialize(it) }
        }

        if (meta.enchants.isNotEmpty()) {
            map["enchantments"] = meta.enchants.mapKeys {
                val key = enchantmentRegistry.getKeyOrThrow(it.key)

                if (key.namespace == "minecraft") {
                    key.key
                } else {
                    key.toString()
                }
            }
        }

        if (meta.itemFlags.isNotEmpty()) {
            map["itemFlags"] = meta.itemFlags.map { it.name }
        }

        if (meta.isUnbreakable) {
            map["unbreakable"] = true
        }

        if (meta is Damageable && meta.hasDamage()) {
            map["damage"] = meta.damage
        }

        if (meta.hasCustomModelDataComponent()) {
            map["customModelData"] = serializeCustomModelData(meta)
        }

        if (meta is LeatherArmorMeta) {
            map["leatherColor"]?.let {
                meta.setColor(ColorSerializer.deserialize(it))
            }
        }
    }

    private fun deserializeMeta(
        meta: ItemMeta,
        map: Map<*, *>
    ) {
        map["displayName"]?.toString()?.let {
            meta.customName(miniMessage.deserialize(it))
        }

        (map["lore"] as? List<*>)?.let { lore ->
            meta.lore(
                lore.filterNotNull().map {
                    miniMessage.deserialize(it.toString())
                }
            )
        }

        (map["enchantments"] as? Map<*, *>)?.let {
            deserializeEnchantments(meta, it)
        }

        (map["itemFlags"] as? List<*>)?.forEach { flag ->
            runCatching {
                ItemFlag.valueOf(flag.toString().uppercase())
            }.onSuccess {
                meta.addItemFlags(it)
            }
        }

        meta.isUnbreakable =
            map["unbreakable"]?.toString().equals(
                "true",
                ignoreCase = true
            )

        if (meta is Damageable) {
            map.number("damage")?.let {
                meta.damage = it.toInt()
            }
        }

        map["customModelData"]?.let {
            deserializeCustomModelData(meta, it)
        }

        if (meta is LeatherArmorMeta) {
            map["leatherColor"]?.let {
                meta.setColor(ColorSerializer.deserialize(it))
            }
        }
    }

    private fun serializeCustomModelData(meta: ItemMeta): Any {
        val component = meta.customModelDataComponent

        if (
            component.floats.size == 1 &&
            component.flags.isEmpty() &&
            component.strings.isEmpty() &&
            component.colors.isEmpty()
        ) {
            return component.floats.single()
        }

        return buildMap {
            if (component.floats.isNotEmpty()) {
                put("floats", component.floats)
            }

            if (component.flags.isNotEmpty()) {
                put("flags", component.flags)
            }

            if (component.strings.isNotEmpty()) {
                put("strings", component.strings)
            }

            if (component.colors.isNotEmpty()) {
                put(
                    "colors",
                    component.colors.map(ColorSerializer::serialize)
                )
            }
        }
    }

    private fun deserializeCustomModelData(
        meta: ItemMeta,
        raw: Any
    ) {
        val component = meta.customModelDataComponent

        when (raw) {
            is Number -> {
                component.floats = listOf(raw.toFloat())
            }

            is Map<*, *> -> {
                (raw["floats"] as? List<*>)?.let {
                    component.floats =
                        it.filterIsInstance<Number>().map(Number::toFloat)
                }

                (raw["flags"] as? List<*>)?.let {
                    component.flags = it.filterIsInstance<Boolean>()
                }

                (raw["strings"] as? List<*>)?.let {
                    component.strings = it.filterIsInstance<String>()
                }

                (raw["colors"] as? List<*>)?.let {
                    component.colors =
                        it.filterNotNull().map(ColorSerializer::deserialize)
                }
            }

            else -> throw IllegalArgumentException(
                "Expected number or map for customModelData, " +
                        "got: ${raw::class.simpleName}"
            )
        }

        meta.setCustomModelDataComponent(component)
    }

    private fun deserializeEnchantments(
        meta: ItemMeta,
        enchantments: Map<*, *>
    ) {
        val registry = enchantmentRegistry

        for ((key, level) in enchantments) {
            if (level !is Number) continue

            val namespacedKey = NamespacedKey.fromString(
                key.toString().lowercase()
            ) ?: continue

            val enchantment = registry.get(namespacedKey) ?: continue

            meta.addEnchant(enchantment, level.toInt(), true)
        }
    }
}

private fun Any.requireMap(type: String): Map<*, *> =
    this as? Map<*, *>
        ?: throw IllegalArgumentException(
            "Expected Map for $type, got: ${this::class.simpleName}"
        )

private fun Map<*, *>.number(key: String): Number? =
    this[key] as? Number

private fun Map<*, *>.int(key: String, default: Int = 0): Int =
    number(key)?.toInt() ?: default

private fun Map<*, *>.double(key: String, default: Double = 0.0): Double =
    number(key)?.toDouble() ?: default

private fun Map<*, *>.float(key: String, default: Float = 0f): Float =
    number(key)?.toFloat() ?: default