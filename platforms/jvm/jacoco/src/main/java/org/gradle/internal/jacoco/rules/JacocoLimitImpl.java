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

package org.gradle.internal.jacoco.rules;

import org.gradle.api.internal.provider.DefaultProperty;
import org.gradle.api.internal.provider.PropertyHost;
import org.gradle.api.provider.Property;
import org.gradle.testing.jacoco.tasks.rules.JacocoLimit;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.util.Objects;

public class JacocoLimitImpl implements JacocoLimit {

    private final Property<String> counter = new DefaultProperty<>(PropertyHost.NO_OP, String.class).convention("INSTRUCTION");
    private final Property<String> value = new DefaultProperty<>(PropertyHost.NO_OP, String.class).convention("COVEREDRATIO");
    private final Property<BigDecimal> minimum = new DefaultProperty<>(PropertyHost.NO_OP, BigDecimal.class);
    private final Property<BigDecimal> maximum = new DefaultProperty<>(PropertyHost.NO_OP, BigDecimal.class);

    @Override
    public Property<String> getCounter() {
        return counter;
    }

    @Override
    public void setCounter(String counter) {
        this.counter.set(counter);
    }

    @Override
    public Property<String> getValue() {
        return value;
    }

    @Override
    public void setValue(String value) {
        this.value.set(value);
    }

    @Override
    public Property<BigDecimal> getMinimum() {
        return minimum;
    }

    @Override
    public void setMinimum(BigDecimal minimum) {
        this.minimum.set(minimum);
    }

    @Override
    public Property<BigDecimal> getMaximum() {
        return maximum;
    }

    @Override
    public void setMaximum(BigDecimal maximum) {
        this.maximum.set(maximum);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }

        JacocoLimitImpl that = (JacocoLimitImpl) o;
        return Objects.equals(counter.getOrNull(), that.counter.getOrNull())
            && Objects.equals(value.getOrNull(), that.value.getOrNull())
            && Objects.equals(minimum.getOrNull(), that.minimum.getOrNull())
            && Objects.equals(maximum.getOrNull(), that.maximum.getOrNull());
    }

    @Override
    public int hashCode() {
        return Objects.hash(counter.getOrNull(), value.getOrNull(), minimum.getOrNull(), maximum.getOrNull());
    }
}
