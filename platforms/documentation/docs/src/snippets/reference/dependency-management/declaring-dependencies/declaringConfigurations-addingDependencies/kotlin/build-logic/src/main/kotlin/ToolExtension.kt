import org.gradle.api.provider.Property

interface ToolExtension {
    val version: Property<String>
}
