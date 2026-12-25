/*
 * Copyright 2023 the original author or authors.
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

package org.gradle.integtests.fixtures.problems

import org.gradle.api.internal.catalog.problems.VersionCatalogProblemId
import org.gradle.internal.jvm.SupportedJavaVersions

class KnownProblemIds {

    static void assertIsKnown(ReceivedProblem problem) {
        assert problem != null
        def definition = problem.definition
        def knownDefinition = KNOWN_DEFINITIONS.find { it ->
            def pattern = it.key
            definition.id.fqid ==~ pattern
        }?.value
        assert knownDefinition != null: "Unknown problem id: ${definition.id.fqid}"
        assert knownDefinition instanceof List: "Known problem definition must be a list of expected display names"
        def definitionWithMatchingDisplayName = knownDefinition.find { definition.id.displayName ==~ it }
        assert definitionWithMatchingDisplayName != null, "Unexpected display name for problem: '${definition.id.displayName}"

        // Walk the group objects rather than splitting the fqid: problem names may contain ':'
        for (def group = definition.id.group; group != null; group = group.parent) {
            def groupFqid = fqidOf(group)
            assert KNOWN_GROUPS[groupFqid] != null: "Unknown problem group: ${groupFqid}"
        }
    }

    private static String fqidOf(ReceivedProblem.ReceivedProblemGroup group) {
        group.parent == null ? group.name : fqidOf(group.parent) + ':' + group.name
    }

    private static final Map<String, String> KNOWN_GROUPS = [
        // predefined groups (org.gradle.api.problems.ProblemGroups) used from integration tests
        'Gradle': 'Gradle',
        'Gradle:Build Definition': 'Build Definition',
        'Gradle:Build Logic': 'Build Logic',
        'Gradle:Configuration Cache': 'Configuration Cache',
        'Gradle:Deprecation': 'Deprecation',
        'Gradle:Invocation': 'Invocation',
        'Gradle:Isolated Projects': 'Isolated Projects',
        'Gradle:DSL Evaluation': 'DSL Evaluation',
        'Gradle:Plugin Validation': 'Plugin Validation',
        'Compilation': 'Compilation',
        'Dependencies': 'Dependencies',
        'Dependencies:Declaration': 'Declaration',
        'Dependencies:Graph Resolution': 'Graph Resolution',
        'Dependencies:Artifact Resolution': 'Artifact Resolution',
        'Compilation:Groovy': 'Groovy',
        'Compilation:Java': 'Java',
        'Compilation:Java:Undefined': 'Undefined',
        'Compilation:java': 'java',
        'Compilation:Kotlin': 'Kotlin',
        'Compilation:Undefined': 'Undefined',
        'Transformation': 'Transformation',
        'Transformation:KMP': 'KMP',
        'Transformation:KMP:JavaScript': 'JavaScript',
        'Others': 'Others',
        'Packaging': 'Packaging',
        'Packaging:Signing': 'Signing',
        'Provisioning': 'Provisioning',
        'Provisioning:Tools and Toolchains': 'Tools and Toolchains',
        'Others:My plugin': 'My plugin',
        'Others:Undefined': 'Undefined',
        'Verification': 'Verification',
        'Verification:Testing': 'Testing',

        // groups from integration tests, all below Others
        'Others:Generic': 'Generic',
        'Others:issues': 'issues',
        'Others:Sample Problems': 'Sample Problems',
        'Others:demo': 'demo',
        'Others:parent': 'parent',
        'Others:parent:problem group': 'problem group',
        'generic': 'Generic',
    ]

    /**
     * This map is used to validate that problems reported have known IDs, and display name.
     * <p>
     * Both the key and value is handled as a regular expression if the value is too dynamic.
     */
    private static final HashMap<String, List<String>> KNOWN_DEFINITIONS = [
        // predefined groups (org.gradle.api.problems.ProblemGroups) used from integration tests
        'Compilation:Java:Unused import': ['Unused import'],
        'Compilation:java:Unused import': ['Unused import'],
        'Compilation:Kotlin:Unused import': ['Unused import'],
        'Compilation:Undefined:Unknown compiler': ['Unknown compiler'],
        'Compilation:Java:Undefined:Unknown compiler': ['Unknown compiler'],
        'Gradle:Build Definition:Deprecated plugin applied': ['Deprecated plugin applied'],
        'Gradle:DSL Evaluation:Script compilation failed': ['Script compilation failed'],
        'Transformation:KMP:JavaScript:Bundle failed': ['Bundle failed'],
        'Transformation:KMP:Compilation failed': ['Compilation failed'],
        'Others:Undefined:Something odd': ['Something odd'],
        'Gradle:Build Logic:Reported problem has no id': ['Reported problem has no id'],
        'Gradle:Build Logic:Reported problem id has no group': ['Reported problem id has no group'],
        'Gradle:Build Logic:Unsupported additional data type in reported problem': ['Unsupported additional data type in reported problem'],
        'Gradle:Build Definition:Configuration name not allowed': ['Configuration name not allowed'],
        'Gradle:Build Definition:Reserved configuration name used': ['Reserved configuration name used'],
        'Gradle:Build Definition:Configuring project with invalid directory': ['Configuring project with invalid directory'],
        'Gradle:Build Logic:Configuration method call not allowed': ['Configuration method call not allowed'],
        'Verification:Testing:Invalid custom test report entry name': ['Invalid custom test report entry name'],
        'Verification:Testing:Duplicate custom test report entry name': ['Duplicate custom test report entry name'],
        'Verification:Testing:Custom test report entry cannot be registered': ['Custom test report entry cannot be registered'],
        'Verification:Testing:Custom test report entries cannot be used with a custom TestReporter': ['Custom test report entries cannot be used with a custom TestReporter'],
        'Verification:Testing:Custom test report entry cannot be rendered': ['Custom test report entry cannot be rendered'],
        'Gradle:Build Logic:Detached configuration cannot extend other configurations': ['Detached configuration cannot extend other configurations'],
        'Gradle:Build Definition:Duplicate project feature registration': ['Duplicate project feature registration'],
        'Gradle:Build Logic:Project feature binds to BuildModel\\.None': ['Project feature binds to BuildModel\\.None'],
        'Gradle:Build Logic:Project feature definition declared safe has an implementation type': ['Project feature definition declared safe has an implementation type'],
        'Gradle:Build Logic:Project feature apply action injects an unknown service': ['Project feature apply action injects an unknown service'],
        'Gradle:Build Logic:Project feature apply action declared safe injects an unsafe service': ['Project feature apply action declared safe injects an unsafe service'],
        'Others:My plugin:Plugin problem': ['Plugin problem'],
        'Dependencies:Declaration:Declaration problem': ['Declaration problem'],
        'Compilation:Java:Compiler initialization failed': ['Compiler initialization failed'],
        'Compilation:Groovy:tools.jar is missing': ['tools.jar is missing'],
        // Java compiler diagnostics are named after javac's message templates, an open set that changes with the JDK
        // version; see JavacDiagnosticNames in java-compiler-worker.
        'Compilation:Java:.+' : ['.*'],
        'Provisioning:Tools and Toolchains:No toolchain download repositories configured': ['No toolchain download repositories configured'],
        'Provisioning:Tools and Toolchains:Daemon JVM toolchain not resolvable for requested platforms': ['Daemon JVM toolchain not resolvable for requested platforms'],
        'Dependencies:Declaration:Version catalog accessor name clash': [VersionCatalogProblemId.ACCESSOR_NAME_CLASH.name],
        'Provisioning:Tools and Toolchains:Invalid JVM installation': ['Invalid JVM installation'],
        'Dependencies:Declaration:Version catalog alias builder not finished': [VersionCatalogProblemId.ALIAS_NOT_FINISHED.name],
        'Dependencies:Declaration:Invalid version catalog dependency notation': [VersionCatalogProblemId.INVALID_DEPENDENCY_NOTATION.name],
        'Dependencies:Declaration:Invalid version catalog plugin notation': [VersionCatalogProblemId.INVALID_PLUGIN_NOTATION.name],
        'Dependencies:Declaration:Invalid version catalog TOML definition': [VersionCatalogProblemId.INVALID_TOML_DEFINITION.name],
        'Dependencies:Declaration:Invalid version notation in version catalog': [VersionCatalogProblemId.INVALID_VERSION_NOTATION.name],
        'Dependencies:Declaration:Invalid version notation': ['Invalid version notation'],
        'Dependencies:Declaration:Reserved version catalog alias name': [VersionCatalogProblemId.RESERVED_ALIAS_NAME.name],
        'Dependencies:Declaration:Import of external version catalog file failed': [VersionCatalogProblemId.CATALOG_FILE_DOES_NOT_EXIST.name],
        'Dependencies:Declaration:Version catalog TOML syntax error': [VersionCatalogProblemId.TOML_SYNTAX_ERROR.name],
        'Dependencies:Declaration:Importing multiple version catalog files is not supported': [VersionCatalogProblemId.TOO_MANY_IMPORT_FILES.name],
        "Dependencies:Declaration:Multiple 'from' invocations in version catalog": [VersionCatalogProblemId.TOO_MANY_IMPORT_INVOCATION.name],
        'Dependencies:Declaration:No version catalog files were resolved to be imported': [VersionCatalogProblemId.NO_IMPORT_FILES.name],
        'Dependencies:Declaration:Unsupported plugin version notation in version catalog': [VersionCatalogProblemId.UNSUPPORTED_PLUGIN_VERSION_NOTATION.name],
        'Gradle:Deprecation:Implicit dependency between tasks in different builds': ['Implicit dependency between tasks in different builds'],
        'Gradle:Deprecation:BuildSrc script': ['BuildSrc script'],
        'Gradle:Deprecation:Custom Task action': ['Custom Task action'],
        'Gradle:Deprecation:Task usage': ['Task usage'],
        'Gradle:Deprecation:Executing Gradle on JVM versions \\d+ and lower': ['Executing Gradle on JVM versions ' + (SupportedJavaVersions.FUTURE_MINIMUM_DAEMON_JAVA_VERSION - 1) + ' and lower'],
        'Gradle:Deprecation:Included build script': ['Included build script'],
        'Gradle:Deprecation:Groovy DSL script runs instead of Kotlin DSL script': ['Groovy DSL script runs instead of Kotlin DSL script'],
        'Gradle:Deprecation:Included build task': ['Included build task'],
        'Gradle:Deprecation:Init script': ['Init script'],
        'Gradle:Deprecation:Plugin': ['Plugin'],
        'Gradle:Deprecation:Plugin script': ['Plugin script'],
        'Gradle:Deprecation:Configuration usage': ['Configuration usage'],
        'Gradle:Deprecation:Configurations should not act as both a resolution root and a variant simultaneously.': ['Configurations should not act as both a resolution root and a variant simultaneously.'],
        'Gradle:Deprecation:Property set via the Gradle-generated \'propName value\' or \'propName\\(value\\)\' syntax in Groovy DSL': ['Property set via the Gradle-generated \'propName value\' or \'propName\\(value\\)\' syntax in Groovy DSL'],
        'Gradle:Deprecation:Querying the output of an artifact transform from a task action without declaring it as a task input': ['Querying the output of an artifact transform from a task action without declaring it as a task input'],
        'Gradle:Deprecation:Method usage': ['Method usage'],
        'Gradle:Deprecation:Missing normalization': ['Missing normalization'],
        'Gradle:Deprecation:Not cacheable without reason': ['Not cacheable without reason'],
        'Gradle:Deprecation:Subclassing ProblemGroup': ['Subclassing ProblemGroup'],
        'Gradle:Deprecation:Depending on another project with the same module coordinates as the current project': ['Depending on another project with the same module coordinates as the current project'],
        'Gradle:Deprecation:Subclassing ProblemId': ['Subclassing ProblemId'],
        'Gradle:Deprecation:Incorrect use of @InputDirectory annotation': ['Incorrect use of @InputDirectory annotation'],
        'Gradle:Deprecation:Incorrect use of @InputFile annotation': ['Incorrect use of @InputFile annotation'],
        'Gradle:Deprecation:Incorrect use of @OutputDirectories annotation': ['Incorrect use of @OutputDirectories annotation'],
        'Gradle:Deprecation:Incorrect use of @OutputDirectory annotation': ['Incorrect use of @OutputDirectory annotation'],
        'Gradle:Deprecation:Incorrect use of @OutputFile annotation': ['Incorrect use of @OutputFile annotation'],
        'Gradle:Deprecation:Incorrect use of @OutputFiles annotation': ['Incorrect use of @OutputFiles annotation'],
        'Gradle:Plugin Validation:test problem': ['test problem'],
        'Gradle:Invocation:Task not found': ['Task not found'],
        'Gradle:Invocation:Project not found': ['Project not found'],
        'Gradle:Configuration Cache:Error writing value': ['Error writing value'],
        'Gradle:Configuration Cache:Unsupported build listener registration': ['Unsupported build listener registration'],
        'Gradle:Configuration Cache:Project accessed at execution time': ['Project accessed at execution time'],
        'Gradle:Isolated Projects:Isolated Projects problems are dangerously ignored': ['Isolated Projects problems are dangerously ignored'],
        'Packaging:Signing:No configured signatory': ['No configured signatory'],
        'Gradle:Build Definition:Plugin applied to the wrong target': ['Plugin applied to the wrong target'],
        'Gradle:Invocation:Ambiguous task name': ['Ambiguous task name'],
        'Gradle:Invocation:Ambiguous project name': ['Ambiguous project name'],
        'Gradle:Invocation:Empty task path': ['Empty task path'],
        'Gradle:Invocation:Missing task name': ['Missing task name'],
        'Gradle:Invocation:Task path with empty segments': ['Task path with empty segments'],
        'Gradle:Invocation:Exclusive task run with other tasks': ['Exclusive task run with other tasks'],
        'Gradle:Configuration Cache:Type unsupported for serialization': ['Type unsupported for serialization'],
        'Gradle:Configuration Cache:Class cannot be encoded': ['Class cannot be encoded'],
        'Gradle:Configuration Cache:Configuration Cache warn mode is enabled': ['Configuration Cache warn mode is enabled'],

        // Plugin Validation
        'Gradle:Plugin Validation:@ServiceReference property is not a build service': ['@ServiceReference property is not a build service'],
        'Gradle:Plugin Validation:Artifact transform should not declare output': ['Artifact transform should not declare output'],
        'Gradle:Plugin Validation:Conflicting annotations': ['Conflicting annotations'],
        'Gradle:Plugin Validation:Ignored annotations on method': ['Ignored annotations on method'],
        'Gradle:Plugin Validation:Ignored annotations on property': ['Ignored annotations on property'],
        'Gradle:Plugin Validation:Ignored property has other annotations': ['Ignored property has other annotations'],
        'Gradle:Plugin Validation:Incompatible annotations': ['Incompatible annotations'],
        'Gradle:Plugin Validation:Incorrect annotations on field': ['Incorrect annotations on field'],
        'Gradle:Plugin Validation:Incorrect use of @Input annotation': ['Incorrect use of @Input annotation'],
        'Gradle:Plugin Validation:Incorrect use of @InputDirectory annotation': ['Incorrect use of @InputDirectory annotation'],
        'Gradle:Plugin Validation:Incorrect use of @InputFile annotation': ['Incorrect use of @InputFile annotation'],
        'Gradle:Plugin Validation:Incorrect use of @OutputDirectories annotation': ['Incorrect use of @OutputDirectories annotation'],
        'Gradle:Plugin Validation:Incorrect use of @OutputDirectory annotation': ['Incorrect use of @OutputDirectory annotation'],
        'Gradle:Plugin Validation:Incorrect use of @OutputFile annotation': ['Incorrect use of @OutputFile annotation'],
        'Gradle:Plugin Validation:Incorrect use of @OutputFiles annotation': ['Incorrect use of @OutputFiles annotation'],
        'Gradle:Plugin Validation:Incorrect use of type annotation': ['Incorrect use of type annotation'],
        'Gradle:Plugin Validation:Invalid annotation in context': ['Invalid annotation in context'],
        'Gradle:Plugin Validation:Missing annotation': ['Missing annotation'],
        'Gradle:Plugin Validation:Missing normalization': ['Missing normalization'],
        'Gradle:Plugin Validation:Mutable type with setter': ['Mutable type with setter'],
        'Gradle:Plugin Validation:Nested type unsupported': ['Nested type unsupported'],
        'Gradle:Plugin Validation:Not cacheable without reason': ['Not cacheable without reason'],
        'Gradle:Plugin Validation:Primitive property annotated with @Optional': ['Primitive property annotated with @Optional'],
        'Gradle:Plugin Validation:Private method with wrong annotation': ['Private method with wrong annotation'],
        'Gradle:Plugin Validation:Private property with wrong annotation': ['Private property with wrong annotation'],
        'Gradle:Plugin Validation:Property declared to be sensitive to absolute paths': ['Property declared to be sensitive to absolute paths'],
        'Gradle:Plugin Validation:Property has redundant getters': ['Property has redundant getters'],
        'Gradle:Plugin Validation:Unsupported nested map key': ['Unsupported nested map key'],
        'Gradle:Plugin Validation:Unsupported value type': ['Unsupported value type'],
        'Gradle:Plugin Validation:Unsupported value type for @Input annotation': ['Unsupported value type for @Input annotation'],

        // Build Logic
        'Gradle:Build Logic:Missing project feature annotation': ['Missing project feature annotation'],
        'Gradle:Build Logic:Property cannot carry dependency': ['Property cannot carry dependency'],
        'Gradle:Build Logic:Property has implicit dependency': ['Property has implicit dependency'],
        'Gradle:Build Logic:Unknown implementation': ['Unknown implementation'],
        'Gradle:Build Logic:Unknown property implementation': ['Unknown property implementation'],

        // Build Definition
        'Gradle:Build Definition:Cannot write to reserved location': ['Cannot write to reserved location'],
        'Gradle:Build Definition:Input file does not exist': ['Input file does not exist'],
        'Gradle:Build Definition:Property has unsupported value': ['Property has unsupported value'],
        'Gradle:Build Definition:Property is not writable': ['Property is not writable'],
        'Gradle:Build Definition:Unexpected input file type': ['Unexpected input file type'],
        'Gradle:Build Definition:Running task ValidatePlugins with an unsupported Java Toolchain': ['Running task ValidatePlugins with an unsupported Java Toolchain'],
        'Gradle:Build Definition:Using task ValidatePlugins without applying the Java Toolchain plugin': ['Using task ValidatePlugins without applying the Java Toolchain plugin'],
        'Gradle:Build Definition:Value not set': ['Value not set'],

        // Build Logic: DCL schema building issues
        'Gradle:Build Logic:A hidden declaration is used in definition': ['A hidden declaration is used in definition'],
        'Gradle:Build Logic:Declaration is both visible and hidden': ['Declaration is both visible and hidden'],
        'Gradle:Build Logic:Illegal usage of type parameter bound by class': ['Illegal usage of type parameter bound by class'],
        'Gradle:Build Logic:Illegal variance in parameterized type usage': ['Illegal variance in parameterized type usage'],
        'Gradle:Build Logic:Non-classifiable type': ['Non-classifiable type'],
        'Gradle:Build Logic:Non-public members in safe feature API': ['Non-public members in safe feature API'],
        'Gradle:Build Logic:Schema building failure': ['Schema building failure'],
        'Gradle:Build Logic:Unit-adding function with lambda': ['Unit-adding function with lambda'],
        'Gradle:Build Logic:Unrecognized member': ['Unrecognized member'],
        'Gradle:Build Logic:Unsafe Java bean property in safe feature API': ['Unsafe Java bean property in safe feature API'],
        'Gradle:Build Logic:Unsafe hidden members in safe feature API': ['Unsafe hidden members in safe feature API'],
        'Gradle:Build Logic:Unsafe injected service property in safe feature API': ['Unsafe injected service property in safe feature API'],
        'Gradle:Build Logic:Unsafe non-abstract member in safe feature API': ['Unsafe non-abstract member in safe feature API'],
        'Gradle:Build Logic:Unsafe non-interface type in safe feature API': ['Unsafe non-interface type in safe feature API'],
        'Gradle:Build Logic:Unsafe non-pure function in safe feature API': ['Unsafe non-pure function in safe feature API'],
        'Gradle:Build Logic:Unsupported generic container type': ['Unsupported generic container type'],
        'Gradle:Build Logic:Unsupported map factory': ['Unsupported map factory'],
        'Gradle:Build Logic:Unsupported nullable read-only property': ['Unsupported nullable read-only property'],
        'Gradle:Build Logic:Unsupported nullable type': ['Unsupported nullable type'],
        'Gradle:Build Logic:Unsupported pair factory': ['Unsupported pair factory'],
        'Gradle:Build Logic:Unsupported type parameter as container type': ['Unsupported type parameter as container type'],
        'Gradle:Build Logic:Unsupported vararg type': ['Unsupported vararg type'],

        // dependency resolution failures
        'Dependencies:Graph Resolution:Project coordinate collision': ['Project coordinate collision'],
        'Dependencies:Graph Resolution:Configuration selected by name is not compatible': ['Configuration selected by name is not compatible'],
        'Dependencies:Graph Resolution:Configuration selected by name is not consumable': ['Configuration selected by name is not consumable'],
        'Dependencies:Graph Resolution:Configuration selected by name does not exist': ['Configuration selected by name does not exist'],
        'Dependencies:Graph Resolution:Multiple variants exist that would match the request': ['Multiple variants exist that would match the request'],
        'Dependencies:Graph Resolution:No variants exist that would match the request': ['No variants exist that would match the request'],
        'Dependencies:Graph Resolution:No variants exist with capabilities that would match the request': ['No variants exist with capabilities that would match the request'],
        'Dependencies:Graph Resolution:No version satisfies the constraints' : ['No version satisfies the constraints'],
        'Dependencies:Graph Resolution:Module rejected due to a capability conflict' : ['Module rejected due to a capability conflict'],

        'Dependencies:Artifact Resolution:Multiple artifact transforms exist that would satisfy the request': ['Multiple artifact transforms exist that would satisfy the request'],
        'Dependencies:Artifact Resolution:No artifacts exist that would match the request': ['No artifacts exist that would match the request'],
        'Dependencies:Artifact Resolution:Multiple artifacts exist that would match the request': ['Multiple artifacts exist that would match the request'],
        'Dependencies:Artifact Resolution:Unknown artifact selection failure': ['Unknown artifact selection failure'],

        'Dependencies:Graph Resolution:Resolution strategy disallows dynamic versions': ['Resolution strategy disallows dynamic versions'],
        'Dependencies:Graph Resolution:Resolution strategy disallows changing versions': ['Resolution strategy disallows changing versions'],

        'Dependencies:Graph Resolution:Unknown resolution failure': ['Unknown resolution failure'],


        // integration test problems
        'Gradle:Deprecation:Some indirect deprecation': ['Some indirect deprecation'],
        'Gradle:Deprecation:Some invocation feature': ['Some invocation feature'],
        'Gradle:Deprecation:Thing has been deprecated.': ['Thing has been deprecated.'],
        'Gradle:Deprecation:Typed task': ['Typed task'],
        'Gradle:Deprecation:test problem': ['test problem'],
        'Others:Generic:problem from spawned thread': ['problem from spawned thread'],
        'Others:Generic:label': ['label'],
        'generic:type': ['label'],
        'Others:parent:problem group:label': ['label'],
        'Others:issues:task finished': ['task finished'],
        'Others:demo:.+': ['.+'],
        'Others:Generic:This is the heading problem text0': ['This is the heading problem text0'],
        'Others:Generic:This is the heading problem text1': ['This is the heading problem text1'],
        'Others:Generic:This is the heading problem text2': ['This is the heading problem text2'],
        'Others:Generic:This is the heading problem text3': ['This is the heading problem text3'],
        'Others:Generic:This is the heading problem text4': ['This is the heading problem text4'],
        'Others:Generic:This is the heading problem text5': ['This is the heading problem text5'],
        'Others:Generic:This is the heading problem text6': ['This is the heading problem text6'],
        'Others:Generic:This is the heading problem text7': ['This is the heading problem text7'],
        'Others:Generic:This is the heading problem text8': ['This is the heading problem text8'],
        'Others:Generic:This is the heading problem text9': ['This is the heading problem text9'],
        'Others:Generic:inner': ['inner'],
        'Others:Generic:outer': ['outer'],
        'Others:Sample Problems:Project is a prototype': ['Project is a prototype'],
        'Gradle:Build Definition:Multiple script files in one directory': ['Multiple script files in one directory'],
        'Gradle:DSL Evaluation:XDL parse error': ['XDL parse error'],
        'Gradle:DSL Evaluation:XDL evaluation error': ['XDL evaluation error'],
        'Gradle:Build Logic:XDL schema registry error': ['XDL schema registry error'],
        'Gradle:Build Definition:Project-local plugins are not supported in XDL': ['Project-local plugins are not supported in XDL'],
        'Gradle:Build Definition:Conflicting XDL defaults': ['Conflicting XDL defaults'],
        'Gradle:Build Logic:XDL plugin dependency cycle': ['XDL plugin dependency cycle'],
        'Gradle:Build Logic:XDL declarative settings plugin applied outside the plugins block': ['XDL declarative settings plugin applied outside the plugins block'],
    ]
}
