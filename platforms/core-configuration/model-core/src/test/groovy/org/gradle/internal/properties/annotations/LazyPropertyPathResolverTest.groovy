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

package org.gradle.internal.properties.annotations

import org.gradle.api.InvalidUserCodeException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty
import org.gradle.util.TestUtil
import org.jspecify.annotations.Nullable
import spock.lang.Specification

class LazyPropertyPathResolverTest extends Specification {

    def "resolves a nested path"() {
        def owner = new Owner()

        expect:
        LazyPropertyPathResolver.resolve(owner, "message", "parameters.message").is(owner.parameters.message)
        LazyPropertyPathResolver.resolve(owner, "files", "parameters.files").is(owner.parameters.files)
    }

    def "resolves a protected getter on the same object"() {
        def owner = new Owner()

        expect:
        LazyPropertyPathResolver.resolve(owner, "flag", "flagProperty").is(owner.flagProperty)
    }

    def "finds boolean is-getters"() {
        expect:
        LazyPropertyPathResolver.findStaticProblem(Owner, "enabled") == "the path ends at type 'boolean', which is not a Provider or a configurable value"
    }

    def "uses the narrowed type of a covariant override"() {
        def owner = new SubOwner()

        expect:
        LazyPropertyPathResolver.resolve(owner, "extra", "parameters.extra").is(owner.parameters.extra)
        LazyPropertyPathResolver.findStaticProblem(SubOwner, "parameters.extra") == null
        LazyPropertyPathResolver.findStaticProblem(Owner, "parameters.extra") == "segment 'extra' has no getter getExtra() or isExtra() on type '${Inputs.name}'"
    }

    def "reports a missing getter with owner, getter and segment"() {
        when:
        LazyPropertyPathResolver.resolve(new Owner(), "message", "parameters.missing")

        then:
        def e = thrown(InvalidUserCodeException)
        e.message == "Cannot resolve @BackedByLazyProperty(\"parameters.missing\") of ${Owner.name}.getMessage(): segment 'missing' has no getter getMissing() or isMissing() on type '${Inputs.name}'."
    }

    def "reports a null segment"() {
        def owner = new Owner()
        owner.parameters = null

        when:
        LazyPropertyPathResolver.resolve(owner, "message", "parameters.message")

        then:
        def e = thrown(InvalidUserCodeException)
        e.message == "Cannot resolve @BackedByLazyProperty(\"parameters.message\") of ${Owner.name}.getMessage(): segment 'parameters' is null."
    }

    def "returns null for a null segment whose getter is declared nullable"() {
        expect:
        LazyPropertyPathResolver.resolve(new UnattachedOwner(), "message", "parameters.message") == null
    }

    def "reports a path that does not end at a lazy type"() {
        when:
        LazyPropertyPathResolver.resolve(new Owner(), "message", "parameters")

        then:
        def e = thrown(InvalidUserCodeException)
        e.message == "Cannot resolve @BackedByLazyProperty(\"parameters\") of ${Owner.name}.getMessage(): the path ends at type '${Inputs.name}', which is not a Provider or a configurable value."
    }

    def "reports an empty segment"() {
        expect:
        LazyPropertyPathResolver.findStaticProblem(Owner, path) == "the path has an empty segment"

        where:
        path << ["", "parameters.", ".parameters", "parameters..message"]
    }

    def "validates paths on declared types"() {
        expect:
        LazyPropertyPathResolver.findStaticProblem(Owner, path) == problem

        where:
        path                     | problem
        "parameters.message" | null
        "parameters.files"   | null
        "flagProperty"           | null
        "parameters.missing" | "segment 'missing' has no getter getMissing() or isMissing() on type '${Inputs.name}'"
        "message"                | "the path ends at type 'java.lang.String', which is not a Provider or a configurable value"
    }

    def "finds the backing path of a getter across the class hierarchy"() {
        expect:
        LazyPropertyPathResolver.findBackingPath(SubOwner, "message") == "parameters.message"
        LazyPropertyPathResolver.findBackingPath(SubOwner, "extra") == "parameters.extra"
        LazyPropertyPathResolver.findBackingPath(SubOwner, "flag") == "flagProperty"
        LazyPropertyPathResolver.findBackingPath(Owner, "extra") == null
        LazyPropertyPathResolver.findBackingPath(Owner, "unknown") == null
    }

    static class Inputs {
        final Property<String> message = TestUtil.objectFactory().property(String)
        final ConfigurableFileCollection files = TestUtil.objectFactory().fileCollection()
    }

    static class SubInputs extends Inputs {
        final Property<String> extra = TestUtil.objectFactory().property(String)
    }

    static class Owner {
        Inputs parameters = new Inputs()
        private final Property<Boolean> flag = TestUtil.objectFactory().property(Boolean)

        Inputs getParameters() {
            return parameters
        }

        @BackedByLazyProperty("parameters.message")
        String getMessage() {
            return parameters.message.getOrNull()
        }

        @BackedByLazyProperty("flagProperty")
        boolean isFlag() {
            return flag.get()
        }

        boolean isEnabled() {
            return true
        }

        protected Property<Boolean> getFlagProperty() {
            return flag
        }
    }

    static class UnattachedOwner {
        @Nullable
        private Inputs getParameters() {
            return null
        }

        @BackedByLazyProperty("parameters.message")
        String getMessage() {
            return null
        }
    }

    static class SubOwner extends Owner {
        private final SubInputs subInputs = new SubInputs()

        @Override
        SubInputs getParameters() {
            return subInputs
        }

        @Override
        String getMessage() {
            return super.getMessage()
        }

        @BackedByLazyProperty("parameters.extra")
        String getExtra() {
            return subInputs.extra.getOrNull()
        }
    }
}
