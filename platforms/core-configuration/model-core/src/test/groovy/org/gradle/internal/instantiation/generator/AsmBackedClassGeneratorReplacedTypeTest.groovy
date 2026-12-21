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

package org.gradle.internal.instantiation.generator

import org.gradle.api.InvalidUserDataException
import org.gradle.api.Named
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ReplacedByType
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Nested
import org.gradle.cache.internal.TestCrossBuildInMemoryCacheFactory
import org.gradle.internal.instantiation.ClassGenerationException
import org.gradle.internal.instantiation.PropertyRoleAnnotationHandler
import org.gradle.util.TestUtil

class AsmBackedClassGeneratorReplacedTypeTest extends AbstractClassGeneratorSpec {
    ClassGenerator generator = AsmBackedClassGenerator.decorateAndInject([], Stub(PropertyRoleAnnotationHandler), [], new TestCrossBuildInMemoryCacheFactory(), 0)

    def "#type.simpleName delegates to the replacement"() {
        def replacement = create(LazyThing)
        def legacy = create(type, replacement)

        expect:
        legacy.label == null
        !legacy.signed
        legacy.retries == 0
        legacy.optional == null

        when:
        legacy.label = "a"
        legacy.signed = true
        legacy.retries = 3
        legacy.optional = true

        then:
        replacement.label.get() == "a"
        replacement.signed.get()
        replacement.retries.get() == 3
        replacement.optional.get()

        when:
        replacement.label = "b"
        replacement.retries = 4

        then:
        legacy.label == "b"
        legacy.retries == 4

        when:
        replacement.label.convention("convention")
        legacy.label = null

        then:
        legacy.label == null
        !replacement.label.present

        where:
        type << [EagerClass, EagerInterface]
    }

    def "implemented methods can bridge a renamed property"() {
        def replacement = create(LazyThing)
        def legacy = create(BridgesRename, replacement)

        when:
        legacy.title = "a"

        then:
        replacement.label.get() == "a"
        legacy.title == "a"
    }

    def "file properties delegate to the replacement"() {
        def replacement = create(LazyFiles)
        def legacy = create(EagerFiles, replacement)
        def file = tmpDir.file("a.txt")
        def dir = tmpDir.file("dir")

        expect:
        legacy.output == null
        legacy.outputDir == null

        when:
        legacy.output = file
        legacy.outputDir = dir

        then:
        replacement.output.get().asFile == file
        replacement.outputDir.get().asFile == dir
        legacy.output == file
        legacy.outputDir == dir

        when:
        replacement.output.convention(replacement.output.get())
        legacy.output = null

        then:
        legacy.output == null
    }

    def "file collection delegates to the replacement"() {
        def replacement = create(LazyFiles)
        def legacy = create(EagerFiles, replacement)
        def (a, b) = [tmpDir.file("a"), tmpDir.file("b")]
        replacement.classpath.from(a, b)

        expect:
        legacy.classpath.is(replacement.classpath)

        when:
        legacy.classpath = legacy.classpath

        then:
        replacement.classpath.files == [a, b] as Set

        when:
        legacy.classpath = null

        then:
        legacy.classpath.empty
    }

    def "file set writes through to the replacement"() {
        def replacement = create(LazyFiles)
        def legacy = create(EagerFiles, replacement)
        def (a, b, c) = [tmpDir.file("a"), tmpDir.file("b"), tmpDir.file("c")]
        def sources = legacy.sources

        expect:
        sources.empty
        sources.add(a)
        !sources.add(a)
        sources.addAll([b, c])
        replacement.sources.files == [a, b, c] as Set

        sources.remove(a)
        !sources.remove(a)
        sources.removeIf { it == b }
        replacement.sources.files == [c] as Set

        when:
        legacy.sources = legacy.sources

        then:
        legacy.sources == [c] as Set

        when:
        replacement.sources.from(a)

        then:
        sources == [c, a] as Set

        when:
        sources.clear()

        then:
        replacement.sources.empty
    }

    def "list writes through to the replacement"() {
        def replacement = create(LazyCollections)
        def legacy = create(EagerCollections, replacement)
        replacement.tags.convention(["a"])
        def tags = legacy.tags

        when:
        tags.add("b")
        tags.addAll(["c", "d", "b"])
        tags.add(0, "first")

        then:
        replacement.tags.get() == ["first", "a", "b", "c", "d", "b"]
        tags == ["first", "a", "b", "c", "d", "b"]

        when:
        def iterator = tags.iterator()
        while (iterator.hasNext()) {
            if (iterator.next() in ["first", "d", "b"]) {
                iterator.remove()
            }
        }

        then:
        replacement.tags.get() == ["a", "c"]

        when:
        tags[0] = "z"
        tags.sort(null)

        then:
        replacement.tags.get() == ["c", "z"]

        when:
        legacy.tags = legacy.tags

        then:
        legacy.tags == ["c", "z"]

        when:
        legacy.tags = null

        then:
        legacy.tags == null
        !replacement.tags.present

        when:
        tags.clear()

        then:
        legacy.tags == []
    }

    def "adding elements keeps providers of the replacement lazy"() {
        def replacement = create(LazyCollections)
        def legacy = create(EagerCollections, replacement)
        def value = "a"
        replacement.tags.add(TestUtil.providerFactory().provider { value })
        replacement.owners.add(TestUtil.providerFactory().provider { value })
        replacement.options.put("k", TestUtil.providerFactory().provider { value })

        when:
        legacy.tags.add("b")
        legacy.owners.add("b")
        legacy.options.put("l", "b")
        value = "changed"

        then:
        replacement.tags.get() == ["changed", "b"]
        replacement.owners.get() == ["changed", "b"] as Set
        replacement.options.get() == [k: "changed", l: "b"]
    }

    def "set writes through to the replacement"() {
        def replacement = create(LazyCollections)
        def legacy = create(EagerCollections, replacement)
        replacement.owners.convention(["a"])
        def owners = legacy.owners

        expect:
        owners.add("b")
        !owners.add("a")
        owners.addAll(["c", "d"])
        owners.removeIf { it in ["a", "c"] }
        !owners.remove("a")
        replacement.owners.get() == ["b", "d"] as Set

        when:
        legacy.owners = null

        then:
        legacy.owners == null
    }

    def "map writes through to the replacement"() {
        def replacement = create(LazyCollections)
        def legacy = create(EagerCollections, replacement)
        replacement.options.convention([a: "1"])
        def options = legacy.options

        expect:
        options.put("b", "2") == null
        options.put("a", "3") == "1"
        replacement.options.get() == [a: "3", b: "2"]

        when:
        options.putAll(c: "4", d: "5")
        options.entrySet().each { it.value = it.value + "0" }
        options.keySet().remove("a")
        options.values().removeIf { it == "20" }

        then:
        replacement.options.get() == [c: "40", d: "50"]
        options.remove("c") == "40"
        options.remove("c") == null
        options == [d: "50"]

        when:
        legacy.options = null

        then:
        legacy.options == null
    }

    def "nested type delegates to the nested replacement"() {
        def replacement = create(LazyParent)
        def legacy = create(EagerParent, replacement)

        when:
        legacy.child.label = "a"
        replacement.child.retries = 2

        then:
        replacement.child.label.get() == "a"
        legacy.child.retries == 2
        legacy.child.is(legacy.child)
    }

    def "properties with the same type return the value of the replacement"() {
        def replacement = create(LazyParent)
        def legacy = create(EagerParent, replacement)

        expect:
        legacy.title.is(replacement.title)
        legacy.count == 3
    }

    def "container elements delegate to the elements of the replacement"() {
        def replacement = create(LazyParent)
        def legacy = create(EagerParent, replacement)
        replacement.items.register("a") { url = "http://a" }

        expect:
        legacy.items.is(legacy.items)
        legacy.items.names == ["a"] as SortedSet
        legacy.items.getByName("a").url == "http://a"

        when:
        legacy.items.create("b").url = "http://b"
        replacement.items.create("c")

        then:
        replacement.items.getByName("b").url.get() == "http://b"
        legacy.items*.name == ["a", "b", "c"]

        when:
        legacy.items.remove(legacy.items.getByName("b"))
        replacement.items.remove(replacement.items.getByName("c"))

        then:
        legacy.items*.name == ["a"]
        replacement.items*.name == ["a"]
    }

    def "cannot add an element that was not created by the container"() {
        def legacy = create(EagerParent, create(LazyParent))
        def other = create(EagerParent, create(LazyParent)).items.create("a")

        when:
        legacy.items.add(other)

        then:
        def e = thrown(InvalidUserDataException)
        e.message == "Cannot add element 'a' to EagerItem container because it was not created by the container."
    }

    def "implements getters that override a getter with another type"() {
        def replacement = create(LazyThing)
        def legacy = create(OverridesGetter, replacement)

        when:
        replacement.label = "a"

        then:
        legacy.label == "a"
        ((HasLabel) legacy).label == "a"
    }

    def "a replaced type can be extension aware"() {
        def legacy = create(ExtensionAwareThing, create(LazyThing))

        when:
        legacy.label = "a"

        then:
        legacy.label == "a"
        legacy.extensions != null
    }

    def "finds all violations of a type"() {
        expect:
        ReplacedTypeInspector.validate(ManyViolations).collect { [it.propertyName, it.description] } == [
            [null, "must not declare constructors"],
            [null, "must not have instance fields"],
            ["label", "of type int cannot be mapped to a property of type org.gradle.api.provider.Property<java.lang.String>"],
            ["other", "has no property with the same name in the type that replaces it"],
            [null, "must not have abstract method 'configure', which is not a getter or setter"],
        ]
    }

    def "finds no violations of #type.simpleName"() {
        expect:
        ReplacedTypeInspector.validate(type).empty

        where:
        type << [LazyThing, EagerClass, EagerInterface, BridgesRename, EagerFiles, EagerCollections, EagerParent, EagerItem, OverridesGetter, ExtensionAwareThing]
    }

    def "fails for nested properties of #type.simpleName"() {
        when:
        create(type, create(replacement))

        then:
        def e = thrown(ClassGenerationException)
        e.message.endsWith(": ${reason}.")

        where:
        type                | replacement          | reason
        NestedWithSetter    | LazyParent           | "property 'child' of type ${EagerInterface.name} must not have an abstract setter"
        NestedNotAnnotated  | LazyParent           | "property 'child' of type ${LazyFiles.name} cannot be mapped to a property of type ${LazyThing.name}"
        ItemsNotAnnotated   | LazyParent           | "property 'items' of type org.gradle.api.NamedDomainObjectContainer<${LazyThing.name}> cannot be mapped to a property of type org.gradle.api.NamedDomainObjectContainer<${LazyItem.name}>"
        NestedOfSettable    | SettableParent       | "property 'child' must not have a setter in the type that replaces it"
    }

    def "fails for #type.simpleName"() {
        when:
        create(type, create(LazyThing))

        then:
        def e = thrown(ClassGenerationException)
        e.message.startsWith("Cannot implement ")
        e.message.endsWith(": ${reason}.")

        where:
        type               | reason
        NotAbstract        | "it must be an abstract class or interface"
        HasField           | "it must not have instance fields"
        HasConstructor     | "it must not declare constructors"
        PartlyImplemented  | "property 'label' must have a getter and setter that are either all abstract or all implemented"
        UnknownProperty    | "property 'other' has no property with the same name in the type that replaces it"
        SetterOnly         | "property 'label' must have a getter"
        AbstractMethod     | "it must not have abstract method 'configure', which is not a getter or setter"
        IncompatibleType   | "property 'label' of type int cannot be mapped to a property of type org.gradle.api.provider.Property<java.lang.String>"
        Related            | "it must not be related by inheritance to the type that replaces it"
        OtherSetterType    | "property 'label' must have a setter that accepts the type returned by its getter"
        FileList           | "property 'sources' of type java.util.List<java.io.File> cannot be mapped to a property of type org.gradle.api.file.ConfigurableFileCollection"
        OtherElementType   | "property 'tags' of type java.util.List<java.lang.Integer> cannot be mapped to a property of type org.gradle.api.provider.ListProperty<java.lang.String>"
        SetToList          | "property 'tags' of type java.util.Set<java.lang.String> cannot be mapped to a property of type org.gradle.api.provider.ListProperty<java.lang.String>"
        OtherValueType     | "property 'options' of type java.util.Map<java.lang.String, java.lang.Integer> cannot be mapped to a property of type org.gradle.api.provider.MapProperty<java.lang.String, java.lang.String>"
        StringSet          | "property 'sources' of type java.util.Set<java.lang.String> cannot be mapped to a property of type org.gradle.api.file.ConfigurableFileCollection"
    }
}

interface HasLabel {
    Object getLabel()
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class OverridesGetter implements HasLabel {
    @Override
    abstract String getLabel()
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class ExtensionAwareThing implements ExtensionAware {
    abstract String getLabel()
    abstract void setLabel(String value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
interface SetterOnly {
    void setLabel(String value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
interface AbstractMethod {
    void configure(String value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class ManyViolations {
    private final String state

    ManyViolations(String state) {
        this.state = state
    }

    abstract int getLabel()
    abstract String getOther()
    abstract void configure(String value)
}

interface LazyItem extends Named {
    Property<String> getUrl()
}

@ReplacedByType(value = LazyItem, removedIn = "2.0")
abstract class EagerItem implements Named {
    abstract String getUrl()
    abstract void setUrl(String value)
}

abstract class LazyParent {
    @Nested
    abstract LazyThing getChild()
    abstract Property<String> getTitle()
    abstract NamedDomainObjectContainer<LazyItem> getItems()
    int getCount() { return 3 }
}

@ReplacedByType(value = LazyParent, removedIn = "2.0")
interface EagerParent {
    EagerInterface getChild()
    Property<String> getTitle()
    NamedDomainObjectContainer<EagerItem> getItems()
    int getCount()
}

@ReplacedByType(value = LazyParent, removedIn = "2.0")
interface NestedWithSetter {
    EagerInterface getChild()
    void setChild(EagerInterface value)
}

@ReplacedByType(value = LazyParent, removedIn = "2.0")
interface NestedNotAnnotated {
    LazyFiles getChild()
}

@ReplacedByType(value = LazyParent, removedIn = "2.0")
interface ItemsNotAnnotated {
    NamedDomainObjectContainer<LazyThing> getItems()
}

interface SettableParent {
    LazyThing getChild()
    void setChild(LazyThing value)
}

@ReplacedByType(value = SettableParent, removedIn = "2.0")
interface NestedOfSettable {
    EagerInterface getChild()
}

interface LazyCollections {
    ListProperty<String> getTags()
    SetProperty<String> getOwners()
    MapProperty<String, String> getOptions()
}

@ReplacedByType(value = LazyCollections, removedIn = "2.0")
interface EagerCollections {
    List<String> getTags()
    void setTags(List<String> value)
    Set<String> getOwners()
    void setOwners(Set<String> value)
    Map<String, String> getOptions()
    void setOptions(Map<String, String> value)
}

@ReplacedByType(value = LazyCollections, removedIn = "2.0")
interface OtherElementType {
    List<Integer> getTags()
}

@ReplacedByType(value = LazyCollections, removedIn = "2.0")
interface SetToList {
    Set<String> getTags()
}

@ReplacedByType(value = LazyCollections, removedIn = "2.0")
interface OtherValueType {
    Map<String, Integer> getOptions()
}

interface LazyFiles {
    RegularFileProperty getOutput()
    DirectoryProperty getOutputDir()
    ConfigurableFileCollection getClasspath()
    ConfigurableFileCollection getSources()
}

@ReplacedByType(value = LazyFiles, removedIn = "2.0")
interface EagerFiles {
    File getOutput()
    void setOutput(File value)
    File getOutputDir()
    void setOutputDir(File value)
    FileCollection getClasspath()
    void setClasspath(FileCollection value)
    Set<File> getSources()
    void setSources(Set<File> value)
}

@ReplacedByType(value = LazyFiles, removedIn = "2.0")
interface FileList {
    List<File> getSources()
    void setSources(List<File> value)
}

@ReplacedByType(value = LazyFiles, removedIn = "2.0")
interface StringSet {
    Set<String> getSources()
    void setSources(Set<String> value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
interface OtherSetterType {
    String getLabel()
    void setLabel(Object value)
}

interface LazyThing {
    Property<String> getLabel()
    Property<Boolean> getSigned()
    Property<Integer> getRetries()
    Property<Boolean> getOptional()
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class EagerClass {
    abstract String getLabel()
    abstract void setLabel(String value)
    abstract boolean isSigned()
    abstract void setSigned(boolean value)
    abstract int getRetries()
    abstract void setRetries(int value)
    abstract Boolean getOptional()
    abstract void setOptional(Boolean value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
interface EagerInterface {
    String getLabel()
    void setLabel(String value)
    boolean isSigned()
    void setSigned(boolean value)
    int getRetries()
    void setRetries(int value)
    Boolean getOptional()
    void setOptional(Boolean value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class BridgesRename {
    protected abstract String getLabel()
    protected abstract void setLabel(String value)
    String getTitle() { return getLabel() }
    void setTitle(String value) { setLabel(value) }
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
class NotAbstract {
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class HasField {
    private String state
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class HasConstructor {
    HasConstructor(LazyThing thing) {}
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class PartlyImplemented {
    abstract String getLabel()
    void setLabel(String value) {}
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class UnknownProperty {
    abstract String getOther()
    abstract void setOther(String value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class IncompatibleType {
    abstract int getLabel()
    abstract void setLabel(int value)
}

@ReplacedByType(value = LazyThing, removedIn = "2.0")
abstract class Related implements LazyThing {
}
