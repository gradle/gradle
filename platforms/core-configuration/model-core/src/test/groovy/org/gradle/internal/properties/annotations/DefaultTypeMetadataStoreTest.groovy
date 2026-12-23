/*
 * Copyright 2017 the original author or authors.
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

package org.gradle.internal.properties.annotations

import org.codehaus.groovy.control.CompilerConfiguration
import org.gradle.api.DefaultTask
import org.gradle.api.Task
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.internal.AbstractTask
import org.gradle.api.internal.ConventionTask
import org.gradle.api.internal.DynamicObjectAware
import org.gradle.api.internal.IConventionAware
import org.gradle.api.internal.tasks.properties.DefaultPropertyTypeResolver
import org.gradle.api.model.ReplacedBy
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.problems.ProblemGroup
import org.gradle.api.provider.Property
import org.gradle.api.services.ServiceReference
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.CompileClasspath
import org.gradle.api.tasks.Console
import org.gradle.api.tasks.Destroys
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputDirectories
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.OutputFiles
import org.gradle.api.tasks.TaskAction
import org.gradle.cache.internal.TestCrossBuildInMemoryCacheFactory
import org.gradle.internal.execution.model.annotations.ModifierAnnotationCategory
import org.gradle.internal.reflect.DefaultTypeValidationContext
import org.gradle.internal.reflect.annotations.AnnotationCategory
import org.gradle.internal.reflect.annotations.impl.DefaultTypeAnnotationMetadataStore
import org.gradle.internal.reflect.validation.TypeValidationContext
import org.gradle.internal.reflect.validation.ValidationMessageChecker
import org.gradle.internal.scripts.ScriptOrigin
import org.gradle.internal.service.ServiceRegistryBuilder
import org.gradle.internal.service.scopes.ExecutionGlobalServices
import org.gradle.util.TestUtil
import spock.lang.Issue
import spock.lang.Shared
import spock.lang.Specification

import javax.inject.Inject
import java.lang.annotation.Annotation
import java.lang.annotation.RetentionPolicy
import java.util.stream.Collectors

import static org.gradle.internal.deprecation.Documentation.userManual
import static org.gradle.internal.execution.model.annotations.ModifierAnnotationCategory.NORMALIZATION
import static org.gradle.internal.reflect.validation.TypeValidationProblemRenderer.renderMinimalInformationAbout
import static org.gradle.util.internal.TextUtil.normaliseLineSeparators

class DefaultTypeMetadataStoreTest extends Specification implements ValidationMessageChecker {
    private static final ProblemGroup TEST_GROUP = ProblemGroup.create("test", "Test")

    static final PROCESSED_PROPERTY_TYPE_ANNOTATIONS = [
        Input, InputFile, InputFiles, InputDirectory, Nested, OutputFile, OutputDirectory, OutputFiles, OutputDirectories, Destroys, LocalState
    ]

    static final UNPROCESSED_PROPERTY_TYPE_ANNOTATIONS = [
        Console, Internal, ReplacedBy
    ]

    static final PROCESSED_METHOD_TYPE_ANNOTATIONS = [
        TaskAction
    ]

    @Shared
    GroovyClassLoader groovyClassLoader
    def services = ServiceRegistryBuilder.builder().provider(new ExecutionGlobalServices()).build()
    def cacheFactory = new TestCrossBuildInMemoryCacheFactory()
    def typeAnnotationMetadataStore = new DefaultTypeAnnotationMetadataStore(
        [CustomCacheable],
        ModifierAnnotationCategory.asMap((PROCESSED_PROPERTY_TYPE_ANNOTATIONS + [SearchPath]) as Set<Class<? extends Annotation>>),
        (PROCESSED_METHOD_TYPE_ANNOTATIONS + [SearchMethod]).stream().collect(Collectors.toMap({ it }, { AnnotationCategory.TYPE })),
        ["java", "groovy"],
        [DefaultTask],
        [Object, GroovyObject],
        [ConfigurableFileCollection, Property],
        UNPROCESSED_PROPERTY_TYPE_ANNOTATIONS,
        [],
        { false },
        cacheFactory
    )
    def propertyTypeResolver = new DefaultPropertyTypeResolver()
    def metadataStore = new DefaultTypeMetadataStore([], services.getAll(PropertyAnnotationHandler), [Classpath, CompileClasspath], services.getAll(FunctionAnnotationHandler), [], typeAnnotationMetadataStore, propertyTypeResolver, cacheFactory, MissingPropertyAnnotationHandler.DO_NOTHING)

    def setupSpec() {
        groovyClassLoader = new GroovyClassLoader(getClass().classLoader)
    }

    static abstract class TaskWithCustomAnnotation extends DefaultTask {
        @SearchPath
        FileCollection searchPath

        @SearchMethod
        void doSearch() { }
    }

    @CustomCacheable
    static class TypeWithCustomAnnotation {
    }

    def "can use custom annotation handler"() {
        def propertyAnnotationHandler = Stub(PropertyAnnotationHandler)
        _ * propertyAnnotationHandler.propertyRelevant >> true
        _ * propertyAnnotationHandler.annotationType >> SearchPath

        def methodAnnotationHandler = Stub(FunctionAnnotationHandler)
        _ * methodAnnotationHandler.annotationType >> SearchMethod

        def metadataStore = new DefaultTypeMetadataStore([], [propertyAnnotationHandler], [], [methodAnnotationHandler], [], typeAnnotationMetadataStore, TestPropertyTypeResolver.INSTANCE, cacheFactory, MissingPropertyAnnotationHandler.DO_NOTHING)

        when:
        def typeMetadata = metadataStore.getTypeMetadata(TaskWithCustomAnnotation)
        def propertiesMetadata = typeMetadata.propertiesMetadata
        def methodsMetadata = typeMetadata.functionMetadata

        then:
        propertiesMetadata.size() == 1
        def propertyMetadata = propertiesMetadata.first()
        propertyMetadata.propertyName == 'searchPath'
        propertyMetadata.propertyType == SearchPath
        typeMetadata.getAnnotationHandlerFor(propertyMetadata) == propertyAnnotationHandler
        collectProblems(typeMetadata).empty

        and:
        methodsMetadata.size() == 1
        def methodMetadata = methodsMetadata.first()
        methodMetadata.methodName == 'doSearch'
        methodMetadata.functionType == SearchMethod
        typeMetadata.getAnnotationHandlerFor(methodMetadata) == methodAnnotationHandler
        collectProblems(typeMetadata).empty
    }

    def "custom annotation handler can inspect for static property problems"() {
        def propertyAnnotationHandler = Stub(PropertyAnnotationHandler)
        _ * propertyAnnotationHandler.propertyRelevant >> true
        _ * propertyAnnotationHandler.annotationType >> SearchPath
        _ * propertyAnnotationHandler.validatePropertyMetadata(_, _) >> { PropertyMetadata metadata, TypeValidationContext context ->
            context.visitPropertyWarning {
                it
                    .forProperty(metadata.propertyName)
                    .id("test-problem", "is broken", TEST_GROUP)
                    .documentedAt(userManual("id", "section"))
                    .details("Test")
            }
        }

        def methodAnnotationHandler = Stub(FunctionAnnotationHandler)
        _ * methodAnnotationHandler.annotationType >> SearchMethod
        _ * methodAnnotationHandler.validateFunctionMetadata(_, _) >> { FunctionMetadata metadata, TypeValidationContext context ->
            context.visitTypeWarning {
                it
                    .forFunction(metadata.getMethodName())
                    .id("test-problem", "is broken", TEST_GROUP)
                    .documentedAt(userManual("id", "section"))
                    .details("Test")
            }
        }

        def metadataStore = new DefaultTypeMetadataStore([], [propertyAnnotationHandler], [], [methodAnnotationHandler], [], typeAnnotationMetadataStore, TestPropertyTypeResolver.INSTANCE, cacheFactory, MissingPropertyAnnotationHandler.DO_NOTHING)

        when:
        def typeMetadata = metadataStore.getTypeMetadata(TaskWithCustomAnnotation)
        def propertiesMetadata = typeMetadata.propertiesMetadata
        def methodsMetadata = typeMetadata.functionMetadata

        then:
        propertiesMetadata.size() == 1
        def propertyMetadata = propertiesMetadata.first()
        propertyMetadata.propertyName == 'searchPath'

        and:
        methodsMetadata.size() == 1
        def methodMetadata = methodsMetadata.first()
        methodMetadata.methodName == 'doSearch'

        and:
        collectProblems(typeMetadata) == [
            dummyPropertyValidationProblemWithLink(null, 'searchPath', 'is broken', 'Test').trim(),
            dummyFunctionValidationProblemWithLink(null, 'doSearch', 'is broken', 'Test').trim()
        ]
    }

    def "custom annotation that is not relevant can have validation problems"() {
        def propertyAnnotationHandler = Stub(PropertyAnnotationHandler)
        _ * propertyAnnotationHandler.propertyRelevant >> false
        _ * propertyAnnotationHandler.annotationType >> SearchPath
        _ * propertyAnnotationHandler.validatePropertyMetadata(_, _) >> { PropertyMetadata metadata, TypeValidationContext context ->
            context.visitPropertyWarning {
                it
                    .forProperty(metadata.propertyName)
                    .id("test-problem", "is broken", TEST_GROUP)
                    .documentedAt(userManual("id", "section"))
                    .details("Test")
            }
        }
        def methodAnnotationHandler = Stub(FunctionAnnotationHandler)
        _ * methodAnnotationHandler.annotationType >> SearchMethod
        _ * methodAnnotationHandler.validateFunctionMetadata(_, _) >> { FunctionMetadata metadata, TypeValidationContext context ->
            context.visitTypeWarning {
                it
                    .forFunction(metadata.getMethodName())
                    .id("test-problem", "is broken", TEST_GROUP)
                    .documentedAt(userManual("id", "section"))
                    .details("Test")
            }
        }

        def metadataStore = new DefaultTypeMetadataStore([], [propertyAnnotationHandler], [], [methodAnnotationHandler], [], typeAnnotationMetadataStore, TestPropertyTypeResolver.INSTANCE, cacheFactory, MissingPropertyAnnotationHandler.DO_NOTHING)

        when:
        def typeMetadata = metadataStore.getTypeMetadata(TaskWithCustomAnnotation)
        def propertiesMetadata = typeMetadata.propertiesMetadata

        then:
        propertiesMetadata.empty
        collectProblems(typeMetadata) == [
            dummyPropertyValidationProblemWithLink(null, 'searchPath', 'is broken', 'Test').trim(),
            dummyFunctionValidationProblemWithLink(null, 'doSearch', 'is broken', 'Test').trim()
        ]
    }

    def "custom type annotation handler can inspect for static type problems"() {
        def typeAnnotationHandler = Stub(TypeAnnotationHandler)
        _ * typeAnnotationHandler.annotationType >> CustomCacheable
        _ * typeAnnotationHandler.validateTypeMetadata(_, _) >> { Class type, TypeValidationContext context ->
            context.visitTypeWarning {
                it
                    .withAnnotationType(type)
                    .id("test-problem", "type is broken", TEST_GROUP)
                    .documentedAt(userManual("id", "section"))
                    .details("Test")
            }
        }

        def metadataStore = new DefaultTypeMetadataStore([typeAnnotationHandler], [], [], [], [], typeAnnotationMetadataStore, TestPropertyTypeResolver.INSTANCE, cacheFactory, MissingPropertyAnnotationHandler.DO_NOTHING)

        when:
        def taskMetadata = metadataStore.getTypeMetadata(DefaultTask)

        then:
        collectProblems(taskMetadata).empty

        when:
        def typeMetadata = metadataStore.getTypeMetadata(TypeWithCustomAnnotation)

        then:
        collectProblems(typeMetadata) == [dummyPropertyValidationProblemWithLink(TypeWithCustomAnnotation.canonicalName, null, 'type is broken', 'Test').trim()]
    }

    def "can override @#parentAnnotation.simpleName property type with @#childAnnotation.simpleName"() {
        def parentTask = groovyClassLoader.parseClass """
            class ParentTask extends org.gradle.api.DefaultTask {
                @$parentAnnotation.name Object getValue() { null }
            }
        """

        def childTask = groovyClassLoader.parseClass """
            class ChildTask extends ParentTask {
                @Override @$childAnnotation.name Object getValue() { null }
            }
        """

        def parentMetadata = metadataStore.getTypeMetadata(parentTask)
        def parentProperty = parentMetadata.propertiesMetadata.first()

        def childMetadata = metadataStore.getTypeMetadata(childTask)
        def childProperty = childMetadata.propertiesMetadata.first()

        expect:
        isOfType(parentProperty, parentAnnotation)
        isOfType(childProperty, childAnnotation)
        collectProblems(parentMetadata).empty
        collectProblems(childMetadata).empty

        where:
        [parentAnnotation, childAnnotation] << [PROCESSED_PROPERTY_TYPE_ANNOTATIONS, PROCESSED_PROPERTY_TYPE_ANNOTATIONS].combinations()*.flatten()
    }

    def "can override @#processedAnnotation.simpleName property type with @#unprocessedAnnotation.simpleName"() {
        def parentTask = groovyClassLoader.parseClass """
            class ParentTask extends org.gradle.api.DefaultTask {
                @$processedAnnotation.name Object getValue() { null }
            }
        """

        def childTask = groovyClassLoader.parseClass """
            class ChildTask extends ParentTask {
                @Override @$unprocessedAnnotation.name Object getValue() { null }
            }
        """

        def parentMetadata = metadataStore.getTypeMetadata(parentTask)
        def parentProperty = parentMetadata.propertiesMetadata.first()

        def childMetadata = metadataStore.getTypeMetadata(childTask)

        expect:
        isOfType(parentProperty, processedAnnotation)
        childMetadata.propertiesMetadata.empty
        collectProblems(parentMetadata).empty
        collectProblems(childMetadata).empty

        where:
        [processedAnnotation, unprocessedAnnotation] << [PROCESSED_PROPERTY_TYPE_ANNOTATIONS, UNPROCESSED_PROPERTY_TYPE_ANNOTATIONS].combinations()*.flatten()
    }

    def "can override @#unprocessedAnnotation.simpleName property type with @#processedAnnotation.simpleName"() {
        def parentTask = groovyClassLoader.parseClass """
            class ParentTask extends org.gradle.api.DefaultTask {
                @$unprocessedAnnotation.name Object getValue() { null }
            }
        """

        def childTask = groovyClassLoader.parseClass """
            class ChildTask extends ParentTask {
                @Override @$processedAnnotation.name Object getValue() { null }
            }
        """

        def parentMetadata = metadataStore.getTypeMetadata(parentTask)

        def childMetadata = metadataStore.getTypeMetadata(childTask)
        def childProperty = childMetadata.propertiesMetadata.first()

        expect:
        parentMetadata.propertiesMetadata.empty
        isOfType(childProperty, processedAnnotation)
        collectProblems(parentMetadata).empty
        collectProblems(childMetadata).empty

        where:
        [processedAnnotation, unprocessedAnnotation] << [PROCESSED_PROPERTY_TYPE_ANNOTATIONS, UNPROCESSED_PROPERTY_TYPE_ANNOTATIONS].combinations()*.flatten()
    }

    abstract class ClasspathPropertyTask extends DefaultTask {
        @Classpath
        FileCollection classpathOnly
        @Classpath
        @InputFiles
        FileCollection classpathInputFiles
        @InputFiles
        @Classpath
        FileCollection inputFilesClasspath
    }

    abstract class CompileClasspathPropertyTask extends DefaultTask {
        @CompileClasspath
        FileCollection classpathOnly
        @CompileClasspath
        @InputFiles
        FileCollection classpathInputFiles
        @InputFiles
        @CompileClasspath
        FileCollection inputFilesClasspath
    }

    // Third-party plugins that need to support Gradle versions both pre- and post-3.2
    // need to declare their @Classpath properties as @InputFiles as well
    @Issue("https://github.com/gradle/gradle/issues/913")
    def "@#annotation.simpleName is recognized as normalization no matter how it's defined"() {
        when:
        def typeMetadata = metadataStore.getTypeMetadata(sampleType)

        then:
        def properties = typeMetadata.propertiesMetadata
        properties*.propertyName as List == ["classpathInputFiles", "classpathOnly", "inputFilesClasspath"]
        properties*.propertyType as List == [InputFiles, InputFiles, InputFiles]
        properties*.getAnnotationForCategory(NORMALIZATION)*.get()*.annotationType() as List == [annotation, annotation, annotation]
        collectProblems(typeMetadata).empty

        where:
        annotation       | sampleType
        Classpath        | ClasspathPropertyTask
        CompileClasspath | CompileClasspathPropertyTask
    }

    def "all properties on #workClass are ignored"() {
        when:
        def typeMetadata = metadataStore.getTypeMetadata(workClass)
        def properties = typeMetadata.propertiesMetadata.findAll { it.propertyType == null }
        def methods = typeMetadata.functionMetadata

        then:
        properties*.propertyName.empty
        methods.empty

        where:
        workClass << [ConventionTask.class, DefaultTask.class, AbstractTask.class, Task.class, Object.class, GroovyObject.class, IConventionAware.class, ExtensionAware.class, ScriptOrigin.class, DynamicObjectAware.class]
    }

    @SuppressWarnings("GrDeprecatedAPIUsage")
    static abstract class SimpleTask extends DefaultTask {
        @Input
        String inputString
        @InputFile
        File inputFile
        @InputDirectory
        File inputDirectory
        @InputFiles
        File inputFiles
        @OutputFile
        File outputFile
        @OutputFiles
        Set<File> outputFiles
        @OutputDirectory
        File outputDirectory
        @OutputDirectories
        Set<File> outputDirectories
        @Destroys
        Set<File> destroys
        @LocalState
        File someCache
        @Inject
        Object injectedService
        @Internal
        Object internal
        @ReplacedBy("inputString")
        String oldProperty
        @Console
        boolean console
        @TaskAction
        void doSomething() { }
    }

    def "can get annotated properties and methods of simple task"() {
        when:
        def typeMetadata = metadataStore.getTypeMetadata(SimpleTask)
        def properties = typeMetadata.propertiesMetadata
        def methods = typeMetadata.functionMetadata

        then:
        properties.propertyName.sort() == ["destroys", "inputDirectory", "inputFile", "inputFiles", "inputString", "outputDirectories", "outputDirectory", "outputFile", "outputFiles", "someCache"]

        and:
        methods.methodName.sort() == ["doSomething"]
    }

    static abstract class TypeWithUnannotatedProperties extends DefaultTask {
        String bad1
        File bad2
        @Input
        String useful
    }

    def "warns about and ignores properties that are not annotated"() {
        when:
        def metadataStore = new DefaultTypeMetadataStore([], services.getAll(PropertyAnnotationHandler), [Classpath, CompileClasspath], [], [], typeAnnotationMetadataStore, propertyTypeResolver, cacheFactory, MissingPropertyAnnotationHandler.MISSING_INPUT_OUTPUT_HANDLER)
        def metadata = metadataStore.getTypeMetadata(TypeWithUnannotatedProperties)

        then:
        metadata.propertiesMetadata.propertyName == ["useful"]
        collectProblems(metadata) == [
            missingAnnotationMessage { property('bad1').missingInputOrOutput().solutions('Annotate it with @Input', 'Mark it as @Internal').includeLink() },
            missingAnnotationMessage { property('bad2').missingInputOrOutput().solutions('Annotate it with @InputFile, @InputDirectory, @OutputFile or @OutputDirectory', 'Mark it as @Internal').includeLink() },
        ]
    }

    @Issue(["https://github.com/gradle/gradle/issues/32218", "https://github.com/gradle/gradle/issues/30927"])
    def "suggests annotations matching the type of unannotated property '#property'"() {
        given:
        def metadataStore = new DefaultTypeMetadataStore([], services.getAll(PropertyAnnotationHandler), [Classpath, CompileClasspath], [], [], typeAnnotationMetadataStore, propertyTypeResolver, cacheFactory, MissingPropertyAnnotationHandler.MISSING_INPUT_OUTPUT_HANDLER)

        expect:
        missingAnnotationSolutions(metadataStore, property) == solutions

        where:
        property                                      | solutions
        'int getValue()'                              | ['Annotate it with @Input', 'Mark it as @Internal']
        'String getValue()'                           | ['Annotate it with @Input', 'Mark it as @Internal']
        'RetentionPolicy getValue()'                  | ['Annotate it with @Input', 'Mark it as @Internal']
        'Property<String> getValue()'                 | ['Annotate it with @Input', 'Mark it as @Internal']
        'ListProperty<String> getValue()'             | ['Annotate it with @Input', 'Mark it as @Internal']
        'MapProperty<String, Integer> getValue()'     | ['Annotate it with @Input', 'Mark it as @Internal']
        'Map<String, String> getValue()'              | ['Annotate it with @Input', 'Mark it as @Internal']
        'List<List<String>> getValue()'               | ['Annotate it with @Input', 'Mark it as @Internal']
        'Map<String, Map<String, String>> getValue()' | ['Annotate it with @Input', 'Mark it as @Internal']
        'File getValue()'                             | ['Annotate it with @InputFile, @InputDirectory, @OutputFile or @OutputDirectory', 'Mark it as @Internal']
        'RegularFileProperty getValue()'              | ['Annotate it with @InputFile or @OutputFile', 'Mark it as @Internal']
        'Provider<RegularFile> getValue()'            | ['Annotate it with @InputFile or @OutputFile', 'Mark it as @Internal']
        'DirectoryProperty getValue()'                | ['Annotate it with @InputDirectory or @OutputDirectory', 'Mark it as @Internal']
        'ConfigurableFileCollection getValue()'       | ['Annotate it with @InputFiles or @OutputFiles', 'Mark it as @Internal']
        'List<File> getValue()'                       | ['Annotate it with @InputFiles, @OutputFiles or @OutputDirectories', 'Mark it as @Internal']
        'List<RegularFile> getValue()'                | ['Annotate it with @InputFiles or @OutputFiles', 'Mark it as @Internal']
        'ListProperty<Directory> getValue()'          | ['Annotate it with @InputFiles or @OutputDirectories', 'Mark it as @Internal']
        'Map<String, File> getValue()'                | ['Annotate it with @OutputFiles or @OutputDirectories', 'Mark it as @Internal']
        'MapProperty<String, RegularFile> getValue()' | ['Annotate it with @OutputFiles', 'Mark it as @Internal']
        'Map<String, Directory> getValue()'           | ['Annotate it with @OutputDirectories', 'Mark it as @Internal']
        'Map<String, FileCollection> getValue()'      | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        '@Optional RegularFileProperty getValue()'    | ['Annotate it with @InputFile or @OutputFile', 'Replace @Optional with @Internal for ignoring this property']
        'Property<Service> getValue()'                | ['Annotate it with @ServiceReference', 'Mark it as @Internal']
        'Property<BuildService<?>> getValue()'        | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Provider<? extends Service> getValue()'      | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'BuildService<?> getValue()'                  | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Service getValue()'                          | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Bean getValue()'                             | ['Annotate it with @Nested', 'Mark it as @Internal']
        'Property<Bean> getValue()'                   | ['Annotate it with @Nested', 'Mark it as @Internal']
        'List<Bean> getValue()'                       | ['Annotate it with @Nested', 'Mark it as @Internal']
        'Map<String, Bean> getValue()'                | ['Annotate it with @Nested', 'Mark it as @Internal']
        'Map<Integer, Bean> getValue()'               | ['Annotate it with @Nested', 'Mark it as @Internal']
        'Map<RetentionPolicy, Bean> getValue()'       | ['Annotate it with @Nested', 'Mark it as @Internal']
        'Map<Long, Bean> getValue()'                  | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Map<PlainBean, Bean> getValue()'             | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Map<Long, SerializableBean> getValue()'      | ['Annotate it with @Input', 'Mark it as @Internal']
        'IterableBean getValue()'                     | ['Annotate it with @Nested', 'Mark it as @Internal']
        'MapBean getValue()'                          | ['Annotate it with @Nested', 'Mark it as @Internal']
        'PlainBean getValue()'                        | ['Annotate it with @Nested and annotate the properties of the nested type', 'Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Property<PlainBean> getValue()'              | ['Annotate it with @Nested and annotate the properties of the nested type', 'Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Property<Coordinates> getValue()'            | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Strings getValue()'                          | ['Annotate it with @Nested and annotate the properties of the nested type', 'Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'SerializablePlainBean getValue()'            | ['Annotate it with @Input', 'Mark it as @Internal']
        'SerializableStrings getValue()'              | ['Annotate it with @Input', 'Mark it as @Internal']
        'Map<PlainBean, String> getValue()'           | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'URL getValue()'                              | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Property<URL> getValue()'                    | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'List<URL> getValue()'                        | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'URI getValue()'                              | ['Annotate it with @Input', 'Mark it as @Internal']
        'ResolvedArtifactResult getValue()'           | ['Add an input or output annotation', 'Mark it as @Internal']
        'Property<ResolvedArtifactResult> getValue()' | ['Add an input or output annotation', 'Mark it as @Internal']
        'ResolvedComponentResult getValue()'          | ['Add an input or output annotation', 'Mark it as @Internal']
        'Property<Usage> getValue()'                  | ['Add an input or output annotation', 'Mark it as @Internal']
        'Attribute<String> getValue()'                | ['Add an input or output annotation', 'Mark it as @Internal']
        'ExecOperations getValue()'                   | ['Add an input or output annotation', 'Mark it as @Internal']
        'TaskWithInput getValue()'                    | ['Add an input or output annotation', 'Mark it as @Internal']
        'TaskProvider<TaskWithInput> getValue()'      | ['Add an input or output annotation', 'Mark it as @Internal']
        'Bean[] getValue()'                           | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'String[] getValue()'                         | ['Annotate it with @Input', 'Mark it as @Internal']
        'TreeNode getValue()'                         | ['Annotate it with @Nested and annotate the properties of the nested type', 'Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'ExpandingNode<String> getValue()'            | ['Annotate it with @Nested and annotate the properties of the nested type', 'Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Object getValue()'                           | ['Add an input or output annotation', 'Mark it as @Internal']
        '@Optional Object getValue()'                 | ['Add an input or output annotation', 'Replace @Optional with @Internal for ignoring this property']
        'Property<Object> getValue()'                 | ['Add an input or output annotation', 'Mark it as @Internal']
        'List<?> getValue()'                          | ['Add an input or output annotation', 'Mark it as @Internal']
        'Map<String, Object> getValue()'              | ['Add an input or output annotation', 'Mark it as @Internal']
        'Map<Object, String> getValue()'              | ['Add an input or output annotation', 'Mark it as @Internal']
        'Arguments getValue()'                        | ['Add an input or output annotation', 'Mark it as @Internal']
        'List getValue()'                             | ['Add an input or output annotation', 'Mark it as @Internal']
        'Map getValue()'                              | ['Add an input or output annotation', 'Mark it as @Internal']
        'Property getValue()'                         | ['Add an input or output annotation', 'Mark it as @Internal']
        'java.util.Optional<String> getValue()'       | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'InputStream getValue()'                      | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Closure getValue()'                          | ['Add an input or output annotation', 'Mark it as @Internal']
        'Closure<String> getValue()'                  | ['Annotate it with @Input', 'Mark it as @Internal']
        'Callable<String> getValue()'                 | ['Annotate it with @Input', 'Mark it as @Internal']
        'Callable<Bean> getValue()'                   | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'Property<Runnable> getValue()'               | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
        'List<Runnable> getValue()'                   | ['Add an input or output annotation and change its type to one that annotation supports', 'Mark it as @Internal']
    }

    def "suggests only annotations supported in the context for unannotated property '#property'"() {
        given:
        def handlers = services.getAll(PropertyAnnotationHandler).findAll { it.annotationType in [Input, Nested] }
        def metadataStore = new DefaultTypeMetadataStore([], handlers, [], [], [], typeAnnotationMetadataStore, propertyTypeResolver, cacheFactory, MissingPropertyAnnotationHandler.MISSING_INPUT_OUTPUT_HANDLER)

        expect:
        missingAnnotationSolutions(metadataStore, property) == solutions

        where:
        property                               | solutions
        'String getValue()'                    | ['Annotate it with @Input']
        'File getValue()'                      | ['Add an input annotation and change its type to one that annotation supports']
        'Property<BuildService<?>> getValue()' | ['Add an input annotation and change its type to one that annotation supports']
        'Bean getValue()'                      | ['Annotate it with @Nested']
        'PlainBean getValue()'                 | ['Annotate it with @Nested and annotate the properties of the nested type', 'Add an input annotation and change its type to one that annotation supports']
        'Object getValue()'                    | ['Add an input annotation']
    }

    def "does not suggest @Nested for unannotated property of a type without annotated properties where @Nested is not supported"() {
        given:
        def handlers = services.getAll(PropertyAnnotationHandler).findAll { it.annotationType in [Input, ServiceReference] }
        def metadataStore = new DefaultTypeMetadataStore([], handlers, [], [], [], typeAnnotationMetadataStore, propertyTypeResolver, cacheFactory, MissingPropertyAnnotationHandler.MISSING_INPUT_OUTPUT_HANDLER)

        expect:
        missingAnnotationSolutions(metadataStore, 'Property<PlainBean> getValue()') == ['Add an input annotation and change its type to one that annotation supports']
    }

    def "suggests adding an annotation regardless of the type of unannotated property '#property' when type suggestions are disabled"() {
        given:
        def metadataStore = new DefaultTypeMetadataStore([], services.getAll(PropertyAnnotationHandler), [], [], [], typeAnnotationMetadataStore, propertyTypeResolver, cacheFactory, MissingPropertyAnnotationHandler.MISSING_INPUT_OUTPUT_HANDLER_WITHOUT_TYPE_SUGGESTIONS)

        expect:
        missingAnnotationSolutions(metadataStore, property) == ['Add an input or output annotation', 'Mark it as @Internal']

        where:
        property << ['String getValue()', 'RegularFileProperty getValue()', 'Object getValue()']
    }

    private static List<String> missingAnnotationSolutions(DefaultTypeMetadataStore metadataStore, String propertyDeclaration) {
        def type = new GroovyClassLoader(DefaultTypeMetadataStoreTest.classLoader, new CompilerConfiguration(targetBytecode: CompilerConfiguration.JDK17)).parseClass("""
            import ${org.gradle.api.tasks.Optional.name}
            import org.gradle.api.artifacts.result.ResolvedArtifactResult
            import org.gradle.api.artifacts.result.ResolvedComponentResult
            import org.gradle.api.attributes.Attribute
            import org.gradle.api.attributes.Usage
            import org.gradle.api.services.BuildService
            import org.gradle.api.services.BuildServiceParameters
            import org.gradle.api.tasks.Input
            import org.gradle.process.ExecOperations
            import java.util.concurrent.Callable
            import ${RetentionPolicy.name}
            import org.gradle.api.file.*
            import org.gradle.api.provider.*
            import org.gradle.api.tasks.TaskProvider

            interface TypeUnderTest {
                $propertyDeclaration
            }

            // Outside of org.gradle packages, which are treated as Gradle's own types
            class Bean { @Input String value }
            class PlainBean { String value }
            class SerializableBean implements Serializable { @Input String value }
            class SerializablePlainBean implements Serializable { String value }
            abstract class TreeNode implements Iterable<TreeNode> {}
            abstract class ExpandingNode<T> implements Iterable<ExpandingNode<List<T>>> {}
            abstract class IterableBean implements Iterable<String> { @Input String value }
            abstract class MapBean implements Map<String, String> { @Input String value }
            abstract class Strings implements Iterable<String> {}
            abstract class SerializableStrings implements Iterable<String>, Serializable {}
            abstract class Service implements BuildService<BuildServiceParameters.None> {}
            abstract class TaskWithInput extends org.gradle.api.DefaultTask { @Input String value }
            class Arguments extends ArrayList<Object> {}
            record Coordinates(String group, String name) {}
        """)
        def validationContext = DefaultTypeValidationContext.withoutRootType(false, TestUtil.problemsService())
        metadataStore.getTypeMetadata(type).visitValidationFailures(null, validationContext)
        def problems = validationContext.errors.findAll { it.definition.id.name == 'Missing annotation' }
        assert problems.size() == 1
        problems[0].solutions
    }

    static abstract class TypeWithUnannotatedMethods extends DefaultTask {
        void bad1() { }
        void bad2() { }
        @TaskAction
        void good() { }
    }

    def "ignores methods that are not annotated"() {
        when:
        def metadataStore = new DefaultTypeMetadataStore([], services.getAll(PropertyAnnotationHandler), [], services.getAll(FunctionAnnotationHandler), [], typeAnnotationMetadataStore, propertyTypeResolver, cacheFactory, MissingPropertyAnnotationHandler.MISSING_INPUT_OUTPUT_HANDLER)
        def metadata = metadataStore.getTypeMetadata(TypeWithUnannotatedMethods)

        then:
        metadata.functionMetadata.methodName == ['good']
    }

    static abstract class TypeWithNonRelevantProperties extends DefaultTask {
        @ReplacedBy("notUseful2")
        String notUseful1
        @Console
        String notUseful2
        @Input
        String useful
    }

    def "ignores properties that are not relevant"() {
        when:
        def metadata = metadataStore.getTypeMetadata(TypeWithNonRelevantProperties)

        then:
        metadata.propertiesMetadata.propertyName == ["useful"]
        collectProblems(metadata) == []
    }

    @SuppressWarnings("GroovyUnusedDeclaration")
    private abstract static class IsGetterTask extends DefaultTask {
        @Input
        private boolean feature1
        private boolean feature2

        boolean isFeature1() {
            return feature1
        }

        void setFeature1(boolean enabled) {
            this.feature1 = enabled
        }

        boolean isFeature2() {
            return feature2
        }

        void setFeature2(boolean enabled) {
            this.feature2 = enabled
        }
    }

    private List<String> collectProblems(TypeMetadata metadata) {
        def problems = TestUtil.problemsService()
        def validationContext = DefaultTypeValidationContext.withoutRootType(false, problems)
        metadata.visitValidationFailures(null, validationContext)
        // the handlers stubbed by this test report into TEST_GROUP; everything else comes from the store
        assert (validationContext.warnings + validationContext.errors)
            .findAll { it.definition.id.group != TEST_GROUP }
            .every { it.definition.id.group == problems.groups.gradle.pluginValidation }
        return validationContext.warnings.collect { normaliseLineSeparators(renderMinimalInformationAbout(it)) } + validationContext.errors.collect { normaliseLineSeparators(renderMinimalInformationAbout(it)) }
    }

    private static boolean isOfType(PropertyMetadata metadata, Class<? extends Annotation> type) {
        metadata.propertyType == type
    }
}
