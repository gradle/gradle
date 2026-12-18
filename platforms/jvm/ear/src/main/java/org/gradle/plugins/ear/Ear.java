/*
 * Copyright 2011 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.gradle.plugins.ear;

import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import org.gradle.api.Action;
import org.gradle.api.Incubating;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Task;
import org.gradle.api.file.CopySpec;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.DuplicatesStrategy;
import org.gradle.api.file.FileCopyDetails;
import org.gradle.api.internal.file.FileCollectionFactory;
import org.gradle.api.internal.file.copy.CopySpecInternal;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.internal.provider.OwnerProvidedSupport;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.internal.execution.OutputChangeListener;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.state.ModelObject;
import org.gradle.plugins.ear.descriptor.DeploymentDescriptor;
import org.gradle.plugins.ear.descriptor.DeploymentDescriptorParameters;
import org.gradle.plugins.ear.descriptor.EarModule;
import org.gradle.plugins.ear.descriptor.internal.DefaultDeploymentDescriptor;
import org.gradle.plugins.ear.descriptor.internal.DefaultEarModule;
import org.gradle.plugins.ear.descriptor.internal.DefaultEarWebModule;
import org.gradle.util.internal.ConfigureUtil;
import org.gradle.util.internal.GUtil;
import org.gradle.work.DisableCachingByDefault;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.io.File;
import java.io.OutputStreamWriter;
import java.util.Locale;

import static java.util.Collections.singleton;
import static org.gradle.api.internal.lambdas.SerializableLambdas.action;
import static org.gradle.api.internal.lambdas.SerializableLambdas.callable;
import static org.gradle.plugins.ear.EarPlugin.DEFAULT_LIB_DIR_NAME;

/**
 * Assembles an EAR archive.
 * @since 1.0
 */
@DisableCachingByDefault(because = "Not worth caching")
public abstract class Ear extends Jar {
    /**
     * The ear extension.
     *
     * @since 1.0
     */
    public static final String EAR_EXTENSION = "ear";

    private DeploymentDescriptor deploymentDescriptor;

    /**
     * Creates a new {@code Ear}.
     *
     * @since 1.0
     */
    @SuppressWarnings({"this-escape", "DefaultCharset"}) //TODO: evaluate errorprone suppression (https://github.com/gradle/gradle/issues/35864)
    public Ear() {
        EarParameters parameters = getParameters();
        getArchiveExtension().set(EAR_EXTENSION);
        getGenerateDeploymentDescriptor().convention(true);
        DefaultDeploymentDescriptor.applyDefaults(parameters.getDeploymentDescriptor());
        CopySpecInternal lib = (CopySpecInternal) getRootSpec().addChildBeforeSpec(getMainSpec()).into(
            callable(() -> GUtil.elvis(getLibDirName(), DEFAULT_LIB_DIR_NAME))
        );
        // getLib() adds a new child on each call, as it did before parameters existed
        OwnerProvidedSupport.handOverPerCall(parameters, "lib", lib::addChild);
        getMainSpec().appendCachingSafeCopyAction(action(details -> {
            if (getGenerateDeploymentDescriptor().get()) {
                checkIfShouldGenerateDeploymentDescriptor(details);
                recordTopLevelModules(details);
            }
        }));

        // create our own metaInf which runs after mainSpec's files
        // this allows us to generate the deployment descriptor after recording all modules it contains
        CopySpecInternal metaInf = (CopySpecInternal) getMainSpec().addChild().into("META-INF");
        CopySpecInternal descriptorChild = metaInf.addChild();
        // the generated descriptor should only be used if one does not already exist
        descriptorChild.setDuplicatesStrategy(DuplicatesStrategy.EXCLUDE);
        descriptorChild.from(callable(() -> {
            final DeploymentDescriptor descriptor = getDeploymentDescriptor();
            if (descriptor != null && getGenerateDeploymentDescriptor().get()) {
                if (descriptor instanceof DefaultDeploymentDescriptor) {
                    // Gradle resolves this callable for the task dependencies, so libDirName must not be read here
                    ((DefaultDeploymentDescriptor) descriptor).defaultLibraryDirectoryTo(getParameters().getLibDirName());
                } else if (descriptor.getLibraryDirectory() == null) {
                    descriptor.setLibraryDirectory(getLibDirName());
                }

                String descriptorFileName = descriptor.getFileName();
                if (descriptorFileName.contains("/") || descriptorFileName.contains(File.separator)) {
                    throw new InvalidUserDataException("Deployment descriptor file name must be a simple name but was " + descriptorFileName);
                }

                // TODO: Consider capturing the `descriptor` as a spec
                //  so any captured manifest attribute providers are re-evaluated
                //  on each run.
                //  See https://github.com/gradle/configuration-cache/issues/168
                final OutputChangeListener outputChangeListener = outputChangeListener();
                return fileCollectionFactory().generated(
                    getTemporaryDirFactory(),
                    descriptorFileName,
                    action(file -> outputChangeListener.invalidateCachesFor(singleton(file.getAbsolutePath()))),
                    action(outputStream ->
                        // delay obtaining contents to account for descriptor changes
                        // (for instance, due to modules discovered)
                        descriptor.writeTo(new OutputStreamWriter(outputStream))
                    )
                );
            }

            return null;
        }));
    }

    private FileCollectionFactory fileCollectionFactory() {
        return getServices().get(FileCollectionFactory.class);
    }

    private OutputChangeListener outputChangeListener() {
        return getServices().get(OutputChangeListener.class);
    }

    private void recordTopLevelModules(FileCopyDetails details) {
        DeploymentDescriptor deploymentDescriptor = getDeploymentDescriptor();
        // since we might generate the deployment descriptor, record each top-level module
        if (deploymentDescriptor != null && details.getPath().lastIndexOf("/") <= 0) {
            EarModule module;
            if (details.getPath().toLowerCase(Locale.ROOT).endsWith(".war")) {
                module = new DefaultEarWebModule(details.getPath(), details.getPath().substring(0, details.getPath().lastIndexOf(".")));
            } else {
                module = new DefaultEarModule(details.getPath());
            }

            deploymentDescriptor.getModules().add(module);
        }
    }

    private void checkIfShouldGenerateDeploymentDescriptor(FileCopyDetails details) {
        DeploymentDescriptor deploymentDescriptor = getDeploymentDescriptor();
        String descriptorPath = deploymentDescriptor != null ? "META-INF/" + deploymentDescriptor.getFileName() : null;
        if (details.getPath().equalsIgnoreCase(descriptorPath)) {
            // the deployment descriptor already exists; no need to generate it
            setDeploymentDescriptor(null);
            details.setDuplicatesStrategy(DuplicatesStrategy.EXCLUDE);
        }
    }

    @Override
    @Inject
    protected abstract ObjectFactory getObjectFactory();

    /**
     * {@inheritDoc}
     *
     * @since 10.0.0
     */
    @Override
    @Incubating
    @Internal
    public abstract EarParameters getParameters();

    /**
     * Configures the deployment descriptor for this EAR archive.
     *
     * <p>The given closure is executed to configure the deployment descriptor. The {@link DeploymentDescriptor} is passed to the closure as its delegate.</p>
     *
     * @param configureClosure The closure.
     * @return This.
     * @since 1.0
     */
    public Ear deploymentDescriptor(@DelegatesTo(value = DeploymentDescriptor.class, strategy = Closure.DELEGATE_FIRST) Closure configureClosure) {
        ConfigureUtil.configure(configureClosure, forceDeploymentDescriptor());
        return this;
    }

    /**
     * Configures the deployment descriptor for this EAR archive.
     *
     * <p>The given action is executed to configure the deployment descriptor.</p>
     *
     * @param configureAction The action.
     * @return This.
     * @since 3.5
     */
    public Ear deploymentDescriptor(Action<? super DeploymentDescriptor> configureAction) {
        configureAction.execute(forceDeploymentDescriptor());
        return this;
    }

    private DeploymentDescriptor forceDeploymentDescriptor() {
        if (deploymentDescriptor == null) {
            DefaultDeploymentDescriptor descriptor = getObjectFactory().newInstance(DefaultDeploymentDescriptor.class);
            descriptor.attach(getParameters().getDeploymentDescriptor());
            deploymentDescriptor = descriptor;
        }
        return deploymentDescriptor;
    }

    // The deploymentDescriptor block of EarParameters creates the descriptor through here: creating it needs the services of the task
    static void createDeploymentDescriptorFor(EarParameters parameters) {
        Task owner = parameters instanceof ModelObject ? ((ModelObject) parameters).getTaskThatOwnsThisObject() : null;
        if (!(owner instanceof Ear) || ((Ear) owner).getParameters() != parameters) {
            throw new IllegalStateException("Cannot create a deployment descriptor for parameters that do not belong to an Ear task.");
        }
        ((Ear) owner).forceDeploymentDescriptor();
    }

    /**
     * A location for dependency libraries to include in the 'lib' directory of the EAR archive.
     * @since 1.0
     */
    @Internal
    @ToBeReplacedByLazyProperty(comment = "Should this be lazy?")
    public CopySpec getLib() {
        return getParameters().getLib();
    }

    /**
     * Adds dependency libraries to include in the 'lib' directory of the EAR archive.
     *
     * <p>The given closure is executed to configure a {@code CopySpec}. The {@link CopySpec} is passed to the closure as its delegate.</p>
     *
     * @param configureClosure The closure.
     * @return The created {@code CopySpec}
     * @since 1.0
     */
    public CopySpec lib(@DelegatesTo(value = CopySpec.class, strategy = Closure.DELEGATE_FIRST) Closure configureClosure) {
        return ConfigureUtil.configure(configureClosure, getLib());
    }

    /**
     * Adds dependency libraries to include in the 'lib' directory of the EAR archive.
     *
     * <p>The given action is executed to configure a {@code CopySpec}.</p>
     *
     * @param configureAction The action.
     * @return The created {@code CopySpec}
     * @since 3.5
     */
    public CopySpec lib(Action<? super CopySpec> configureAction) {
        CopySpec copySpec = getLib();
        configureAction.execute(copySpec);
        return copySpec;
    }

    /**
     * The name of the library directory in the EAR file. Default is "lib".
     * @since 1.0
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.libDirName")
    public String getLibDirName() {
        return getParameters().getLibDirName().getOrNull();
    }

    /**
     * Sets the lib dir name.
     *
     * @since 1.0
     */
    public void setLibDirName(@Nullable String libDirName) {
        EagerPropertySupport.setEager(getParameters().getLibDirName(), libDirName);
    }

    /**
     * Should deploymentDescriptor be generated?
     *
     * @since 6.0
     */
    @Input
    public Property<Boolean> getGenerateDeploymentDescriptor() {
        return getParameters().getGenerateDeploymentDescriptor();
    }

    /**
     * The deployment descriptor configuration.
     * @since 1.0
     */
    @Internal
    @ToBeReplacedByLazyProperty
    public DeploymentDescriptor getDeploymentDescriptor() {
        return deploymentDescriptor;
    }

    /**
     * Sets the deployment descriptor.
     *
     * @since 1.0
     */
    public void setDeploymentDescriptor(DeploymentDescriptor deploymentDescriptor) {
        DeploymentDescriptorParameters parameters = getParameters().getDeploymentDescriptor();
        if (this.deploymentDescriptor instanceof DefaultDeploymentDescriptor && this.deploymentDescriptor != deploymentDescriptor) {
            ((DefaultDeploymentDescriptor) this.deploymentDescriptor).detach();
        }
        if (deploymentDescriptor instanceof DefaultDeploymentDescriptor) {
            ((DefaultDeploymentDescriptor) deploymentDescriptor).attachReplacing(parameters);
        } else if (deploymentDescriptor == null) {
            DefaultDeploymentDescriptor.unsetAll(parameters);
        }
        this.deploymentDescriptor = deploymentDescriptor;
    }

    /**
     * The application directory. Added to the produced archive by default.
     * <p>
     * The {@code ear} plugin sets the default value for all {@code Ear} tasks to {@code src/main/application}.
     * <p>
     * Note, that if the {@code ear} plugin is not applied then this property is ignored.
     *
     * @since 7.1
     */
    @Internal
    public DirectoryProperty getAppDirectory() {
        return getParameters().getAppDirectory();
    }
}
