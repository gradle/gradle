import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

// tag::task[]
@CacheableTask
public abstract class GenerateJaxbClasses extends DefaultTask {
    @Classpath
    public abstract ConfigurableFileCollection getToolClasspath();

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getSchema();

    @Input
    public abstract Property<String> getPackageName();

    @OutputDirectory
    public abstract DirectoryProperty getOutputDir();

    @Inject
    protected abstract ExecOperations getExecOperations();

    @TaskAction
    public void generate() throws IOException {
        File buildFile = new File(getTemporaryDir(), "build.xml");
        Files.writeString(buildFile.toPath(), """
            <project name="jaxb">
                <taskdef name="xjc" classname="com.sun.tools.xjc.XJCTask"/>
                <target name="generate">
                    <xjc schema="${schema}" destdir="${destdir}" package="${package}"/>
                </target>
            </project>
            """);

        getExecOperations().javaexec(spec -> {
            spec.classpath(getToolClasspath());
            spec.getMainClass().set("org.apache.tools.ant.Main");
            spec.args(
                "-buildfile", buildFile.getAbsolutePath(),
                "-Dschema=" + getSchema().get().getAsFile().getAbsolutePath(),
                "-Ddestdir=" + getOutputDir().get().getAsFile().getAbsolutePath(),
                "-Dpackage=" + getPackageName().get(),
                "generate"
            );
        });
    }
}
// end::task[]
