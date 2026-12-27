import org.gradle.api.provider.Property

interface ToolExtension {
    Property<String> getVersion()
}
