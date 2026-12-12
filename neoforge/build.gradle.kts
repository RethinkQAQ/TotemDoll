plugins {
    id("multiloader-loader")
    id("net.neoforged.moddev") version "2.0.150"
}

configureTotemDollMixinSupport(TotemDollMixinTarget.NEOFORGE)
val convertedAccess = configureAccessConversion()

neoForge {
    version = commonMod.dep("neoforge")
    accessTransformers.from(convertedAccess.flatMap { it.output })
    if (stonecutter.eval(commonMod.mc, "<=1.21.11")) {
        parchment {
            minecraftVersion = commonMod.mc
            mappingsVersion = commonMod.dep("parchment")
        }
    }
    runs {
        register("client") {
            client()
            ideName = "NeoForge Client ${commonMod.mc}"
            disableIdeRun()
        }
    }
    mods {
        register(commonMod.id) {
            sourceSet(sourceSets.main.get())
        }
    }
    dependencies {
        val rcui = "com.github.RethinkQAQ.RethinkConfigUiLib:rethink-config-ui-lib-${commonMod.mc}-neoforge:${commonMod.prop("mod.rcui")}"

        jarJar(implementation(rcui) { isTransitive = false })

        if (stonecutter.eval(commonMod.mc, ">=26.3")) {
            val tinyfd = "org.lwjgl:lwjgl-tinyfd:${commonMod.dep("lwjgl-tinyfd")}"
            jarJar(implementation(tinyfd) {
                exclude(group = "org.lwjgl", module = "lwjgl")
            }!!)
            listOf("windows", "windows-arm64", "linux", "linux-arm64", "macos", "macos-arm64").forEach { platform ->
                jarJar(implementation("$tinyfd:natives-$platform") {
                    exclude(group = "org.lwjgl", module = "lwjgl")
                }!!)
            }
        }
    }
}

tasks.matching { it.name == "runClient" }.configureEach {
    enabled = providers.gradleProperty("run.client").map(String::toBoolean).orElse(true).get()
}
