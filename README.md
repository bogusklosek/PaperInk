<div align="center">

<img src="https://capsule-render.vercel.app/api?type=waving&color=0:1e1b4b,100:7c3aed&height=200&section=header&text=PaperInk&fontSize=64&fontColor=ffffff&fontAlignY=36&desc=Kotlin-first%20configs%20for%20Paper&descSize=18&descAlignY=58" alt="PaperInk" width="100%"/>

[![JitPack](https://jitpack.io/v/bogusklosek/PaperInk.svg)](https://jitpack.io/#bogusklosek/PaperInk)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Java](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)
![Paper](https://img.shields.io/badge/Paper-26.3-1f6feb)

**Your config is a Kotlin class. PaperInk writes it as YAML, JSON or TOML with your comments, reads it back with type checks, and when a server admin breaks the file, shows them the line and how to fix it.**

![YAML](https://img.shields.io/badge/YAML-cb171e)
![JSON](https://img.shields.io/badge/JSON-000000)
![TOML 1.0](https://img.shields.io/badge/TOML_1.0-9c4221)
![comments](https://img.shields.io/badge/comments-2ea44f)
![env variables](https://img.shields.io/badge/%24env()_variables-2ea44f)
![migrations](https://img.shields.io/badge/migrations-2ea44f)
![validation](https://img.shields.io/badge/validation-2ea44f)
![compiler-style errors](https://img.shields.io/badge/compiler--style_errors-2ea44f)

[Quick start](#quick-start) · [Wiki](https://github.com/bogusklosek/PaperInk/wiki) · [Benchmarks](#benchmarks) · [Contributing](#contributing)

</div>

## What it is

PaperInk is a config library for Paper plugins written in Kotlin. You declare a class with default values; PaperInk creates the file on the first start, loads it on every start after, and saves your changes back. It reads Kotlin types as they are: data classes, nullability, default values, enums, `Duration` and value classes. It does not need `kotlin-reflect` or the kotlinx.serialization compiler plugin.

```kotlin
@Header("MyPlugin settings")
class PluginConfig : InkConfig() {
    @Comment("Shown in the server list")
    var motd: String = "Welcome!"

    @Comment("How long a teleport waits")
    var teleportDelay: Duration = 3.seconds

    @Range(min = 1, max = 500)
    var maxHomes: Int = 3

    var database: Database = Database()
}

data class Database(
    val host: String = "localhost",
    val port: Int = 3306,
    @Comment("Write \$env(DB_PASSWORD) to read it from the environment")
    val password: String = "",
)
```

The first start writes `plugins/MyPlugin/config.yml`:

```yaml
# MyPlugin settings

# Shown in the server list
motd: Welcome!
# How long a teleport waits
teleportDelay: "3s"
maxHomes: 3
database:
  host: localhost
  port: 3306
  # Write $env(DB_PASSWORD) to read it from the environment
  password: ""
```

When an admin writes `maxHomes: 1000`, the plugin's log says:

```text
config.yml was not loaded: wrong value at maxHomes
error: 1000 is out of range
 --> plugins/MyPlugin/config.yml:3:11
  |
2 | teleportDelay: 3s
3 | maxHomes: 1000
  |           ^^^^ must be from 1 to 500
  |
  = note: the file was not changed
```

## Why PaperInk

The usual config libraries for Bukkit and Paper (Okaeri Configs, Configurate, ConfigLib) are written for Java. General serializers such as Jackson and kotlinx.serialization read and write files fast, but they were not built for files that people edit by hand.

| | PaperInk | Jackson / kotlinx.serialization |
|---|---|---|
| Comments in the written file | `@Comment` and `@Header`, in YAML and TOML | Jackson writes none; for kotlinx.serialization it depends on the format library |
| A typo in a key | a warning with *did you mean …?* | ignored or an exception, per setting |
| A wrong value | file, line, column, a caret and a hint, for the admin | an exception message, for the developer |
| Secrets | `$env(NAME)` in the file, kept as written on save | none built in |
| Old files | numbered migrations, with a backup | none built in |
| A failed load | the config keeps its old values | up to you |
| Kotlin classes | data classes, `var` properties, defaults, value classes | Jackson needs `jackson-module-kotlin`; kotlinx needs `@Serializable` and its compiler plugin |

## Benchmarks

Loading and saving one config of about 1.2 MiB; the file size differs by format and library. *Warm* is after JIT warm-up; *cold* is the first load or save in a new JVM. Measured on one machine, so read the ratios, not the milliseconds.

| library | format | file size | warm load | warm save | cold load | cold save |
|---|---|---:|---:|---:|---:|---:|
| **PaperInk** | yml | 1261 KiB | **36.9 ms** | **7.1 ms** | **282.3 ms** | **63.4 ms** |
| **PaperInk** | json | 1632 KiB | **11.0 ms** | **11.1 ms** | **122.0 ms** | **58.3 ms** |
| **PaperInk** | toml | 1150 KiB | **9.8 ms** | **9.4 ms** | **138.6 ms** | **61.4 ms** |
| Okaeri | yml | 1145 KiB | 80.0 ms | 106.0 ms | 383.0 ms | 426.5 ms |
| Okaeri | json | 1632 KiB | 26.2 ms | 40.5 ms | 250.1 ms | 178.3 ms |
| Okaeri | toml | 1108 KiB | 30.2 ms | 35.0 ms | 324.1 ms | 206.7 ms |
| Configurate | yml | 1331 KiB | 85.2 ms | 98.6 ms | 495.8 ms | 389.2 ms |
| Configurate | json | 1633 KiB | 43.7 ms | 59.9 ms | 339.3 ms | 235.4 ms |
| ConfigLib | yml | 1145 KiB | 60.4 ms | 45.8 ms | 314.8 ms | 214.2 ms |
| Jackson | yml | 1186 KiB | 24.3 ms | 18.7 ms | 474.5 ms | 370.8 ms |
| Jackson | json | 1394 KiB | 7.2 ms | 2.9 ms | 400.6 ms | 322.1 ms |
| Jackson | toml | 1108 KiB | 15.0 ms | 3.1 ms | 422.1 ms | 319.3 ms |
| kotlinx.serialization | yml | 1203 KiB | 50.3 ms | 22.8 ms | 276.5 ms | 131.7 ms |
| kotlinx.serialization | json | 2141 KiB | 4.8 ms | 10.7 ms | 94.6 ms | 70.9 ms |
| kotlinx.serialization | toml | 1370 KiB | 125.5 ms | 39.0 ms | 443.2 ms | 188.2 ms |

- Against the other config libraries, PaperInk loads YAML 1.6–2.3× faster and saves it 6–15× faster.
- PaperInk has the fastest cold save in every format, and the fastest warm TOML load.
- Jackson is faster warm in JSON and TOML, and kotlinx.serialization loads JSON faster. They are serializers: no migrations, no `$env()` references, no reports for the admin.

## Quick start

**1. Add the dependency** (JitPack; Java 25):

```kotlin
repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.273-stable")
    implementation("com.github.bogusklosek.PaperInk:paperink-bukkit:<version>")
}
```

`<version>` is a release tag from the JitPack badge above, or `master-SNAPSHOT`. Shade PaperInk into your plugin jar, for example with the Shadow plugin.

**2. Declare a config** like `PluginConfig` above.

**3. Register it when the plugin starts:**

```kotlin
class MyPlugin : JavaPlugin() {
    lateinit var settings: PluginConfig

    override fun onEnable() {
        val configs = ConfigManager(folder = dataFolder, logger = slF4JLogger)
        settings = configs.register<PluginConfig>("config.yml")
    }

    fun reloadSettings(): Boolean = runCatching { settings.load() }.isSuccess
}
```

`register` writes the file with every default when it does not exist, and loads it when it does. A failed `load()` logs the report, throws, and leaves both the file and the config as they were.

<details>
<summary><b>Key concepts</b></summary>

- **A config** extends `InkConfig`: each public `var` is a key. Nested sections are data classes or classes with `var` properties. Private and `@Transient` properties stay out of the file. → [Config classes](https://github.com/bogusklosek/PaperInk/wiki/Config-classes)
- **The format** follows the file extension: `.json`, `.toml`, YAML for anything else. → [Formats](https://github.com/bogusklosek/PaperInk/wiki/Formats)
- **Types**: strings, numbers, booleans, chars, UUIDs, `Duration`, enums, lists, sets, maps, value classes and your own classes. Anything else gets a `TypeSerializer`. → [Types and serializers](https://github.com/bogusklosek/PaperInk/wiki/Types-and-serializers)
- **Rules** come from `@Range`, `@Pattern` and a `validate { }` block, checked on every load and save. → [Validation](https://github.com/bogusklosek/PaperInk/wiki/Validation)
- **Secrets** stay out of the file: `password: $env(DB_PASSWORD)`. → [Environment variables](https://github.com/bogusklosek/PaperInk/wiki/Environment-variables)
- **Old files** are brought up to date by numbered migrations, with a backup. → [Migrations](https://github.com/bogusklosek/PaperInk/wiki/Migrations)
- **Problems** are logged once, in plain words, with the line and a fix. → [Error reports](https://github.com/bogusklosek/PaperInk/wiki/Error-reports)

</details>

## Formats

| | YAML | JSON | TOML |
|---|:---:|:---:|:---:|
| Chosen for | `.yml`, `.yaml`, any other | `.json` | `.toml` |
| `@Comment` / `@Header` written | ✅ | ❌ | ✅ |
| `null` | `null` | `null` | left out |
| Error position (line, column) | ✅ | ✅ | ✅ |
| Parser | own loader, SnakeYAML for anchors and tags | own | own, TOML 1.0 |

## Modules

| Module | What it has | Depends on |
|---|---|---|
| `paperink-core` | configs, formats, serializers, reports; runs without a server | SLF4J API, SnakeYAML |
| `paperink-bukkit` | serializers for `Location`, `Vector`, `Color`, `ItemStack` | `paperink-core`, Paper API (compile only) |

## Wiki

| Page | What it covers |
|---|---|
| [Getting started](https://github.com/bogusklosek/PaperInk/wiki/Getting-started) | installing, the first config, reloading, use outside Paper |
| [Config classes](https://github.com/bogusklosek/PaperInk/wiki/Config-classes) | keys, sections, comments, load and save, reload listeners, threads |
| [Formats](https://github.com/bogusklosek/PaperInk/wiki/Formats) | YAML, JSON and TOML in detail, your own format |
| [Types and serializers](https://github.com/bogusklosek/PaperInk/wiki/Types-and-serializers) | built-in types, `Duration`, value classes, collections, custom serializers |
| [Bukkit serializers](https://github.com/bogusklosek/PaperInk/wiki/Bukkit-serializers) | `Location`, `Vector`, `Color`, `ItemStack` |
| [Validation](https://github.com/bogusklosek/PaperInk/wiki/Validation) | `@Range`, `@Pattern`, `validate { }` |
| [Environment variables](https://github.com/bogusklosek/PaperInk/wiki/Environment-variables) | `$env(NAME)` references |
| [Migrations](https://github.com/bogusklosek/PaperInk/wiki/Migrations) | `schema-version`, migration steps, backups |
| [Error reports](https://github.com/bogusklosek/PaperInk/wiki/Error-reports) | what the admin sees, and the exceptions your code gets |

## Contributing

Contributions are welcome, no formalities needed. Open an issue for a bug or an idea, or send a pull request straight away.

```bash
./gradlew build   # compiles and runs the tests (Java 25)
```

A pull request with a test for what it changes gets merged faster.

## License

No license has been chosen yet.
