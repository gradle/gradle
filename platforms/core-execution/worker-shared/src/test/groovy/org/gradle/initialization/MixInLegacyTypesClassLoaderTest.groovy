/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.initialization

import org.gradle.internal.classloader.FilteringClassLoader
import org.gradle.internal.classloader.VisitableURLClassLoader
import org.gradle.internal.classpath.ClassPath
import org.gradle.internal.classpath.DefaultClassPath
import org.gradle.internal.reflect.JavaReflectionUtil
import org.gradle.test.fixtures.file.TestNameTestDirectoryProvider
import org.junit.Rule
import spock.lang.Specification

import javax.tools.ToolProvider

class MixInLegacyTypesClassLoaderTest extends Specification {
    @Rule
    TestNameTestDirectoryProvider tmpDir = new TestNameTestDirectoryProvider(getClass())
    def classesDir = tmpDir.file("classes")
    def srcDir = tmpDir.file("source")


    def "add getters for String constants"() {
        given:
        def className = "org.gradle.api.plugins.JavaLibraryDistributionPlugin"

        def original = compileJavaToDir(className, """
            package org.gradle.api.plugins;
            class JavaLibraryDistributionPlugin {
                public static final String SOME_CONST = "Value";
                public static final String SOME_CONST_WITH_GETTER = "Other Value";
                public static final String SOME_CONST_WITH_RHS_EXPRESSION = doSomething("Derived Value");
                public static final String SOME_CONST_WITH_RHS_EXPRESSION_AND_GETTER = doSomething("Other Derived Value");
                public static String getSomeStuff() { return SOME_CONST; }
                public static String getSOME_CONST_WITH_GETTER() { return SOME_CONST_WITH_GETTER; }
                public static String getSOME_CONST_WITH_RHS_EXPRESSION_AND_GETTER() { return SOME_CONST_WITH_RHS_EXPRESSION_AND_GETTER; }
                String _prop;
                String getProp() { return _prop; }
                void setProp(String value) { _prop = value; }
                private static String doSomething(String arg) { return arg; }
            }
        """)

        when:
        original.getMethod("getSOME_CONST")

        then:
        thrown java.lang.NoSuchMethodException

        when:
        original.getMethod("getSOME_CONST_WITH_RHS_EXPRESSION")

        then:
        thrown java.lang.NoSuchMethodException

        expect:
        def loader = new MixInLegacyTypesClassLoader(groovyClassLoader, DefaultClassPath.of(classesDir), new DefaultLegacyTypesSupport())

        def cl = loader.loadClass(className)
        cl.classLoader.is(loader)

        cl.SOME_CONST == "Value"
        cl.getSOME_CONST() == "Value"

        cl.SOME_CONST_WITH_GETTER == "Other Value"
        cl.getSOME_CONST_WITH_GETTER() == "Other Value"

        cl.SOME_CONST_WITH_RHS_EXPRESSION == "Derived Value"
        cl.getSOME_CONST_WITH_RHS_EXPRESSION() == "Derived Value"

        cl.SOME_CONST_WITH_RHS_EXPRESSION_AND_GETTER == "Other Derived Value"
        cl.getSOME_CONST_WITH_RHS_EXPRESSION_AND_GETTER() == "Other Derived Value"
    }

    def "add getters for booleans"() {
        given:
        def className = "org.gradle.api.plugins.JavaLibraryDistributionPlugin"

        def original = compileJavaToDir(className, """
            package org.gradle.api.plugins;
            class JavaLibraryDistributionPlugin {
                private boolean someBoolean = true;
                private boolean booleanWithGetter = false;
                private static boolean staticBoolean = true;
                public boolean publicBoolean = true;
                public boolean isSomeBoolean() { return someBoolean; }
                public boolean isBooleanWithGetter() { return booleanWithGetter; }
                public boolean getBooleanWithGetter() { return booleanWithGetter; }
                public boolean isWithoutField() { return true; }
                public static boolean isStaticBoolean() { return true; }
            }
        """)

        when:
        original.getMethod("getSomeBoolean")

        then:
        thrown java.lang.NoSuchMethodException

        expect:
        def loader = new MixInLegacyTypesClassLoader(groovyClassLoader, DefaultClassPath.of(classesDir), new DefaultLegacyTypesSupport())

        def cl = loader.loadClass(className)
        def obj = JavaReflectionUtil.newInstance(cl)
        obj.getSomeBoolean() == true
        obj.someBoolean == true

        obj.getBooleanWithGetter() == false
        obj.isBooleanWithGetter() == false
        obj.booleanWithGetter == false

        obj.publicBoolean == true

        when:
        cl.getMethod("getWithoutField")

        then:
        thrown java.lang.NoSuchMethodException

        when:
        cl.getMethod("getPublicBoolean")

        then:
        thrown java.lang.NoSuchMethodException

        when:
        cl.getMethod("getStaticBoolean")

        then:
        thrown java.lang.NoSuchMethodException
    }
    def "add getters for booleans backed by lazy properties"() {
        given:
        def className = "org.gradle.api.plugins.JavaLibraryDistributionPlugin"
        srcDir.createDir()
        srcDir.file("BackedByLazyProperty.java").text = """
            package org.gradle.internal.instrumentation.api.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface BackedByLazyProperty {
                String value();
            }
        """
        srcDir.file("Base.java").text = """
            package org.gradle.api.plugins;
            public class Base {
                public boolean getInherited() { return true; }
                public void setInherited(boolean value) { }
            }
        """

        def original = compileJavaToDir(className, """
            package org.gradle.api.plugins;
            import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
            class JavaLibraryDistributionPlugin extends Base {
                private final boolean[] lazy = { true };
                @BackedByLazyProperty("parameters.lazy")
                public boolean isLazy() { return lazy[0]; }
                public void setLazy(boolean value) { lazy[0] = value; }
                @BackedByLazyProperty("parameters.inherited")
                public boolean isInherited() { return getInherited(); }
                public boolean isWithoutAnnotation() { return true; }
                public void setWithoutAnnotation(boolean value) { }
                @BackedByLazyProperty("parameters.withoutSetter")
                public boolean isWithoutSetter() { return true; }
            }
        """, srcDir.file("BackedByLazyProperty.java"), srcDir.file("Base.java"))

        when:
        original.getMethod("getLazy")

        then:
        thrown java.lang.NoSuchMethodException

        expect:
        def loader = new MixInLegacyTypesClassLoader(groovyClassLoader, DefaultClassPath.of(classesDir), new DefaultLegacyTypesSupport())

        def cl = loader.loadClass(className)
        def obj = JavaReflectionUtil.newInstance(cl)
        obj.getLazy() == true
        obj.setLazy(false)
        obj.getLazy() == false
        obj.isLazy() == false

        cl.getMethod("getInherited").declaringClass.name == "org.gradle.api.plugins.Base"
        obj.isInherited() == true

        when:
        cl.getMethod("getWithoutAnnotation")

        then:
        thrown java.lang.NoSuchMethodException

        when:
        cl.getMethod("getWithoutSetter")

        then:
        thrown java.lang.NoSuchMethodException
    }

    def "does not mix GroovyObject into other types"() {
        given:
        def className = "org.gradle.api.plugins.Thing"

        def original = compileJavaToDir(className, """
            package org.gradle.api.plugins;
            class Thing {
            }
        """)
        !GroovyObject.isAssignableFrom(original)

        expect:
        def loader = new MixInLegacyTypesClassLoader(groovyClassLoader, DefaultClassPath.of(classesDir), new DefaultLegacyTypesSupport())

        def cl = loader.loadClass(className)
        cl.classLoader.is(loader)
        !GroovyObject.isAssignableFrom(cl)
        cl.protectionDomain.codeSource.location == classesDir.toURI().toURL()
        cl.package.name == "org.gradle.api.plugins"
    }

    def "mixes in empty interfaces for old types that were removed"() {
        expect:
        def loader = new MixInLegacyTypesClassLoader(groovyClassLoader, ClassPath.EMPTY, new DefaultLegacyTypesSupport())

        def cl = loader.loadClass("org.gradle.messaging.actor.ActorFactory")
        cl.classLoader.is(loader)
        cl.interface
        cl.protectionDomain.codeSource.location == null
        cl.package.name == "org.gradle.messaging.actor"
    }

    def "fails for unknown class"() {
        def loader = new MixInLegacyTypesClassLoader(groovyClassLoader, ClassPath.EMPTY, new DefaultLegacyTypesSupport())

        when:
        loader.loadClass("org.gradle.Unknown")

        then:
        ClassNotFoundException e = thrown()
    }

    ClassLoader getGroovyClassLoader() {
        def spec = new FilteringClassLoader.Spec()
        spec.allowPackage("groovy")
        return new FilteringClassLoader(getClass().classLoader, spec)
    }

    def compileJavaToDir(String className, String text, File... otherSources) {
        srcDir.createDir()
        def srcFile = srcDir.file(className + ".java")
        srcFile.text = text

        def compiler = ToolProvider.systemJavaCompiler
        classesDir.createDir()

        def fileManager = compiler.getStandardFileManager(null, null, null)
        def task = compiler.getTask(null, fileManager, null, ["-d", classesDir.path], null, fileManager.getJavaFileObjects(([srcFile] + otherSources.toList()) as File[]))
        assert task.call()
        def cl = VisitableURLClassLoader.fromClassPath("groovy-loader", groovyClassLoader, DefaultClassPath.of(classesDir))
        cl.loadClass(className)
    }
}
