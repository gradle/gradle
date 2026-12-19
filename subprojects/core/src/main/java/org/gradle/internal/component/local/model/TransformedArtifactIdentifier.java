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

package org.gradle.internal.component.local.model;

import org.gradle.api.artifacts.component.ComponentArtifactIdentifier;
import org.gradle.api.artifacts.component.ComponentIdentifier;
import org.gradle.internal.DisplayName;
import org.jspecify.annotations.Nullable;

/**
 * Identifies a file produced by transforming an input artifact.
 */
public class TransformedArtifactIdentifier implements ComponentArtifactIdentifier, DisplayName {
    private final ComponentArtifactIdentifier inputArtifactId;
    // TODO: This is not unique enough to identify a transformed artifact. Output files of a transform or chain with the same name but different directories collide.
    //  Fixing that is rather involved though and no one has yet reported this as a problem, so leaving it for now.
    private final String fileName;
    private final int hashCode;

    public TransformedArtifactIdentifier(ComponentArtifactIdentifier inputArtifactId, String fileName) {
        this.inputArtifactId = inputArtifactId;
        this.fileName = fileName;
        this.hashCode = 31 * inputArtifactId.hashCode() + fileName.hashCode();
    }

    @Override
    public ComponentIdentifier getComponentIdentifier() {
        return inputArtifactId.getComponentIdentifier();
    }

    /**
     * The identifier of the input artifact that was transformed to produce this artifact.
     *
     * @return the identifier of the input artifact
     */
    public ComponentArtifactIdentifier getInputArtifactId() {
        return inputArtifactId;
    }

    public String getFileName() {
        return fileName;
    }

    @Override
    public String getDisplayName() {
        return inputArtifactId.getDisplayName() + " -> " + fileName;
    }

    @Override
    public String getCapitalizedDisplayName() {
        return getDisplayName();
    }

    @Override
    public String toString() {
        return getDisplayName();
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (obj == this) {
            return true;
        }
        if (obj == null || obj.getClass() != getClass()) {
            return false;
        }
        TransformedArtifactIdentifier other = (TransformedArtifactIdentifier) obj;
        return inputArtifactId.equals(other.inputArtifactId) && fileName.equals(other.fileName);
    }

    @Override
    public int hashCode() {
        return hashCode;
    }
}
