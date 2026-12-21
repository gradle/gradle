/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.api.specs;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OrSpecTest extends AbstractCompositeSpecTest {

    public org.gradle.api.specs.CompositeSpec createCompositeSpec(Spec... specs) {
        return new OrSpec(specs);
    }

    public org.gradle.api.specs.CompositeSpec<Object> createOtherCompositeSpec(Spec<Object>... specs) {
        return new AndSpec<Object>(specs);
    }

    @Test
    public void isSatisfiedWhenNoSpecs() {
        assertTrue(new OrSpec().isSatisfiedBy(new Object()));
    }

    @Test
    public void isSatisfiedByWithOneTrue() {
        assertTrue(new OrSpec(createAtomicElements(false, true, false)).isSatisfiedBy(new Object()));
    }

    @Test
    public void isSatisfiedByWithAllFalse() {
        assertFalse(new OrSpec(createAtomicElements(false, false, false)).isSatisfiedBy(new Object()));
    }

    @Test
    public void emptyLosesVacuousTruthAsReceiver() {
        Spec<Object> unsatisfied = createAtomicElements(false)[0];
        assertFalse(OrSpec.<Object>empty().or(unsatisfied).isSatisfiedBy(new Object()));
    }

    @Test
    public void emptyKeepsVacuousTruthAsMember() {
        Spec<Object> unsatisfied = createAtomicElements(false)[0];
        assertTrue(new OrSpec<Object>(unsatisfied).or(OrSpec.<Object>empty()).isSatisfiedBy(new Object()));
    }

    @Test
    public void emptyIsEqualToNewSpecWithoutMembers() {
        assertEquals(new OrSpec<Object>(), OrSpec.empty());
    }

    @Test
    public void toStringListsMemberSpecs() {
        assertEquals("OrSpec[]", OrSpec.empty().toString());
        OrSpec<Object> spec = new OrSpec<Object>(AndSpec.empty(), Specs.satisfyNone());
        assertEquals("OrSpec[AndSpec[], SATISFIES_NONE]", spec.toString());
    }
}
