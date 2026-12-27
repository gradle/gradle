/*
 * Copyright 2026 the original author or authors.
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

package org.gradle.buildinit.plugins.internal.xdl;

import org.gradle.buildinit.plugins.internal.BuildContentGenerationContext;
import org.gradle.buildinit.plugins.internal.BuildContentGenerator;
import org.gradle.buildinit.plugins.internal.BuildGenerator;
import org.gradle.buildinit.plugins.internal.InitSettings;
import org.gradle.buildinit.plugins.internal.TemplateOperationFactory;
import org.gradle.buildinit.plugins.internal.VersionCatalogDependencyRegistry;
import org.gradle.buildinit.plugins.internal.modifiers.BuildInitDsl;
import org.gradle.buildinit.plugins.internal.modifiers.BuildInitTestFramework;
import org.gradle.buildinit.plugins.internal.modifiers.ComponentType;
import org.gradle.buildinit.plugins.internal.modifiers.Language;
import org.gradle.buildinit.plugins.internal.modifiers.ModularizationOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Generates a build written in XDL, with the {@code com.example.greeting} declarative plugin.
 */
public class XdlBuildGenerator implements BuildGenerator {

    public enum Layout {
        STARTER(Language.JAVA),
        JAVA_PLUGIN(Language.JAVA),
        KOTLIN_PLUGIN(Language.KOTLIN);

        private final Language reactionLanguage;

        Layout(Language reactionLanguage) {
            this.reactionLanguage = reactionLanguage;
        }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(XdlBuildGenerator.class);

    private static final String BUILDS_PAGE = "https://declarative.gradle.org/gradle/builds/";
    private static final String PLUGINS_PAGE = "https://declarative.gradle.org/gradle/plugins/";

    private final String id;
    private final ComponentType componentType;
    private final Layout layout;
    private final TemplateOperationFactory templateOperationFactory;
    private final List<? extends BuildContentGenerator> generators;

    public XdlBuildGenerator(String id, ComponentType componentType, Layout layout, TemplateOperationFactory templateOperationFactory, List<? extends BuildContentGenerator> generators) {
        this.id = id;
        this.componentType = componentType;
        this.layout = layout;
        this.templateOperationFactory = templateOperationFactory;
        this.generators = generators;
    }

    @Override
    public void generate(InitSettings settings) {
        LOGGER.warn("XDL is an experimental feature.");
        BuildContentGenerationContext context = new BuildContentGenerationContext(new VersionCatalogDependencyRegistry(false));
        for (BuildContentGenerator generator : generators) {
            generator.generate(settings, context);
        }
        if (layout == Layout.STARTER) {
            generateStarter(settings);
        } else {
            generatePluginSettings(settings);
            generatePluginProject(settings, "");
        }
    }

    private void generateStarter(InitSettings settings) {
        xdlFile(settings, "starter/settings.gradle.xdl", "settings.gradle.xdl", BUILDS_PAGE,
            "The com.example.greeting plugin is built by the included build-logic build, and is used by the app project.");
        xdlFile(settings, "starter/build.gradle.xdl", "app/build.gradle.xdl", BUILDS_PAGE,
            "The greetingApp block is defined by the com.example.greeting plugin in build-logic.",
            "Run ./gradlew -q :app:greet to print the greeting.");
        xdlFile(settings, "starter/build-logic/settings.gradle.xdl", "build-logic/settings.gradle.xdl", PLUGINS_PAGE,
            "The settings of the plugin build. The declarativePlugins project type comes from the declarative-plugins plugin.");
        generatePluginProject(settings, "build-logic/");
    }

    private void generatePluginSettings(InitSettings settings) {
        if (layout.reactionLanguage == Language.KOTLIN) {
            xdlFile(settings, "plugin/kotlin/settings.gradle.xdl", "settings.gradle.xdl", PLUGINS_PAGE,
                "The settings of the plugin build. The declarativePluginsKotlin project type comes from the declarative-plugins plugin.",
                "With embedded-kotlin, the Kotlin toolchain of this Gradle version is on the build classpath.",
                "The Kotlin artifacts are resolved from Maven Central.");
        } else {
            xdlFile(settings, "plugin/java/settings.gradle.xdl", "settings.gradle.xdl", PLUGINS_PAGE,
                "The settings of the plugin build. The declarativePlugins project type comes from the declarative-plugins plugin.");
        }
    }

    private void generatePluginProject(InitSettings settings, String directory) {
        String language = layout.reactionLanguage.getName();
        xdlFile(settings, "plugin/" + language + "/build.gradle.xdl", directory + "build.gradle.xdl", PLUGINS_PAGE,
            "The project that builds the com.example.greeting plugin.",
            "Its schema and descriptor are in src/main/xdl, and its reaction in src/main/" + language + ".");
        xdlFile(settings, "plugin/demo-plugin.xdls", directory + "src/main/xdl/demo-plugin.xdls", PLUGINS_PAGE,
            "The schema of the com.example.greeting plugin.");
        xdlFile(settings, "plugin/com.example.greeting.xdl", directory + "src/main/xdl/com.example.greeting.xdl", PLUGINS_PAGE,
            "The descriptor of the com.example.greeting plugin. The file name is the plugin id.");
        String reaction = "GreetingReaction." + layout.reactionLanguage.getExtension();
        templateOperationFactory.newTemplateOperation()
            .withTemplate("xdl/plugin/" + language + "/" + reaction + ".template")
            .withTarget(settings.getTarget().file(directory + "src/main/" + language + "/com/example/greeting/" + reaction).getAsFile())
            .withBinding("fileComment", settings.isWithComments()
                ? "This source file was generated by the Gradle 'init' task\n\n"
                + "The reaction of the com.example.greeting plugin: a greet task on each project with a greetingApp block.\n"
                + "See " + PLUGINS_PAGE
                : "")
            .overwrite()
            .create()
            .generate();
    }

    private void xdlFile(InitSettings settings, String template, String target, String page, String... description) {
        templateOperationFactory.newTemplateOperation()
            .withTemplate("xdl/" + template + ".template")
            .withTarget(settings.getTarget().file(target).getAsFile())
            .withBinding("fileComment", settings.isWithComments() ? lineComment(page, description) : "")
            .withBinding("projectName", settings.getProjectName().replace("\\", "\\\\").replace("\"", "\\\""))
            // An XDL file with a second top-level body is invalid, so a second init run must not append
            .overwrite()
            .create()
            .generate();
    }

    private static String lineComment(String page, String... description) {
        StringBuilder comment = new StringBuilder("// This file was generated by the Gradle 'init' task.\n//\n");
        for (String line : description) {
            comment.append("// ").append(line).append('\n');
        }
        return comment.append("// See ").append(page).append("\n\n").toString();
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public ComponentType getComponentType() {
        return componentType;
    }

    @Override
    public boolean productionCodeUses(Language language) {
        return componentType != ComponentType.BASIC && layout.reactionLanguage == language;
    }

    @Override
    public boolean supportsJavaTargets() {
        return false;
    }

    @Override
    public Set<ModularizationOption> getModularizationOptions() {
        return Collections.singleton(ModularizationOption.SINGLE_PROJECT);
    }

    @Override
    public Set<BuildInitDsl> getDsls() {
        return Collections.singleton(BuildInitDsl.XDL);
    }

    @Override
    public BuildInitDsl getDefaultDsl() {
        return BuildInitDsl.XDL;
    }

    @Override
    public boolean supportsProjectName() {
        return true;
    }

    @Override
    public boolean supportsPackage() {
        return false;
    }

    @Override
    public Set<BuildInitTestFramework> getTestFrameworks(ModularizationOption modularizationOption) {
        return Collections.singleton(BuildInitTestFramework.NONE);
    }

    @Override
    public BuildInitTestFramework getDefaultTestFramework(ModularizationOption modularizationOption) {
        return BuildInitTestFramework.NONE;
    }

    @Override
    public List<String> getDefaultProjectNames() {
        return Collections.emptyList();
    }

    @Override
    public Optional<String> getFurtherReading(InitSettings settings) {
        return Optional.empty();
    }
}
