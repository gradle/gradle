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

package org.gradle.internal.tools.api.impl;

import org.jspecify.annotations.Nullable;

import static com.google.common.base.Strings.nullToEmpty;

public class InnerClassMember extends AccessibleMember implements Comparable<InnerClassMember> {

    @Nullable
    private final String outerName;
    @Nullable
    private final String innerName;

    public InnerClassMember(int access, String name, @Nullable String outerName, @Nullable String innerName) {
        super(access, name);
        this.outerName = outerName;
        this.innerName = innerName;
    }

    @Nullable
    public String getInnerName() {
        return innerName;
    }

    @Nullable
    public String getOuterName() {
        return outerName;
    }

    @Override
    public int compareTo(InnerClassMember o) {
        int result = super.compare(o);
        if (result == 0) {
            result = nullToEmpty(outerName).compareTo(nullToEmpty(o.outerName));
        }
        return result != 0 ? result : nullToEmpty(innerName).compareTo(nullToEmpty(o.innerName));
    }
}
