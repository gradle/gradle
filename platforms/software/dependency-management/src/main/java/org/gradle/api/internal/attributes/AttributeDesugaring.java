/*
 * Copyright 2019 the original author or authors.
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
package org.gradle.api.internal.attributes;

import org.gradle.api.Named;
import org.gradle.api.artifacts.component.ComponentSelector;
import org.gradle.api.artifacts.component.ModuleComponentSelector;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.internal.Cast;
import org.gradle.internal.component.external.model.DefaultModuleComponentSelector;
import org.gradle.internal.component.local.model.DefaultProjectComponentSelector;
import org.gradle.internal.model.InMemoryCacheFactory;
import org.gradle.internal.model.InMemoryLoadingCache;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;

import javax.inject.Inject;
import java.util.Set;

@ServiceScope(Scope.BuildTree.class)
public class AttributeDesugaring {
    private final InMemoryLoadingCache<ImmutableAttributes, ImmutableAttributes> desugared;
    private final AttributesFactory attributesFactory;

    @Inject
    public AttributeDesugaring(AttributesFactory attributesFactory, InMemoryCacheFactory cacheFactory) {
        this.attributesFactory = attributesFactory;
        this.desugared = cacheFactory.createIdentityCache(this::doDesugar);
    }

    /**
     * Desugars attributes so that what we're going to serialize consists only of String, Boolean, or Integer attributes,
     * and not their original types.
     * @return desugared attributes
     */
    public ImmutableAttributes desugar(ImmutableAttributes attributes) {
        if (attributes.isEmpty()) {
            return attributes;
        }
        return desugared.get(attributes);
    }

    private ImmutableAttributes doDesugar(ImmutableAttributes key) {
        AttributeContainerInternal mutable = attributesFactory.mutable();
        Set<Attribute<?>> keySet = key.keySet();
        for (Attribute<?> attribute : keySet) {
            Object value = key.getAttribute(attribute);
            Attribute<Object> desugared = Cast.uncheckedCast(attribute);
            if (attribute.getType() == Boolean.class || attribute.getType() == String.class || attribute.getType() == Integer.class) {
                mutable.attribute(desugared, value);
            } else {
                desugared = Cast.uncheckedCast(Attribute.of(attribute.getName(), String.class));
                mutable.attribute(desugared, desugarValue(value));
            }
        }
        return mutable.asImmutable();
    }

    /**
     * Reduces an attribute value to a String, so that a desugared value describes the same thing
     * attribute matching compared.
     * <p>
     * For a {@link Named} value that form is {@link Named#getName()}, as used by
     * {@code DefaultImmutableAttributesEntry#desugar} when it coerces a typed value for matching and
     * by {@code ModuleMetadataSpecBuilder#attributeValueFor} when it publishes one.
     * <p>
     * {@link Enum#name()} is used for a plain (non-{@link Named}) {@link Enum}, which
     * {@code Attribute.of} deprecates rather than rejects until Gradle 10. An enum may override
     * {@link Object#toString()}, in which case it is neither the form the other reducers write nor
     * the one {@code CoercingStringValueSnapshot} coerces back via {@code Enum.valueOf}.
     */
    private static String desugarValue(Object value) {
        if (value instanceof Named) {
            return ((Named) value).getName();
        } else if (value instanceof Enum) {
            // TODO: Remove support for raw Enums in Gradle 10.0.0
            return ((Enum<?>) value).name();
        } else {
            return value.toString();
        }
    }

    public ComponentSelector desugarSelector(ComponentSelector selector) {
        if (selector instanceof ModuleComponentSelector) {
            ModuleComponentSelector module = (ModuleComponentSelector) selector;
            AttributeContainer moduleAttributes = module.getAttributes();
            if (!moduleAttributes.isEmpty()) {
                ImmutableAttributes attributes = ((AttributeContainerInternal) moduleAttributes).asImmutable();
                return DefaultModuleComponentSelector.newSelector(module.getModuleIdentifier(), module.getVersionConstraint(), desugar(attributes), module.getCapabilitySelectors());
            }
        }
        if (selector instanceof DefaultProjectComponentSelector) {
            DefaultProjectComponentSelector projectSelector = (DefaultProjectComponentSelector) selector;
            AttributeContainer projectAttributes = projectSelector.getAttributes();
            if (!projectAttributes.isEmpty()) {
                ImmutableAttributes attributes = ((AttributeContainerInternal) projectAttributes).asImmutable();
                return DefaultProjectComponentSelector.withAttributes(projectSelector, desugar(attributes));
            }
        }
        return selector;
    }
}
