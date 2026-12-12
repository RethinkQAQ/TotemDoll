import com.rethinkqaq.gradle.aw2at.AccessWidenerConverter
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.language.jvm.tasks.ProcessResources

@CacheableTask
abstract class ConvertAccessWidenerToAt : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val accessWidener: RegularFileProperty

    @get:Input
    abstract val namespace: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun convert() {
        AccessWidenerConverter.convert(
            accessWidener.get().asFile,
            output.get().asFile,
            namespace.get()
        )
    }
}

fun Project.configureAccessConversion(): TaskProvider<ConvertAccessWidenerToAt> {
    val accessWidener = rootProject.file(
        "common/src/main/resources/accesswideners/${commonMod.mc}-${commonMod.id}.accesswidener"
    )
    check(accessWidener.isFile) { "Missing Access Widener: ${accessWidener.path}" }

    val task = tasks.register("convertAccessWidenerToAt", ConvertAccessWidenerToAt::class.java) {
        this.accessWidener.set(accessWidener)
        this.namespace.set(if (commonMod.unobfuscated) "official" else "named")
        this.output.set(layout.buildDirectory.file("generated/access-transformer/accesstransformer.cfg"))
    }
    tasks.named("processResources", ProcessResources::class.java) {
        from(task) { into("META-INF") }
    }
    return task
}
