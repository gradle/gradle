/*
 * Copyright 2012 the original author or authors.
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

package org.gradle.api.internal.artifacts.repositories.resolver;

import org.gradle.api.artifacts.ModuleIdentifier;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.internal.artifacts.repositories.PatternHelper;
import org.gradle.internal.component.external.model.ModuleComponentArtifactMetadata;
import org.gradle.internal.component.model.IvyArtifactName;
import org.gradle.internal.resource.ExternalResourceName;
import org.gradle.internal.uri.UriDisplay;

import java.net.URI;
import java.util.Map;
import java.util.regex.Pattern;

public class M2ResourcePattern extends AbstractResourcePattern {
    private static final Pattern TIMESTAMPED_REVISION = Pattern.compile("-\\[revision]");
    // Not a token that a pattern can use: it stands for the revision in the file name of a unique snapshot
    private static final String TIMESTAMPED_REVISION_KEY = "gradle:timestampedRevision";

    public M2ResourcePattern(String pattern) {
        super(pattern);
    }

    public M2ResourcePattern(URI baseUri, String pattern) {
        super(baseUri, pattern);
    }

    @Override
    public String toString() {
        return "M2 pattern '" + UriDisplay.maskUserInfo(getPattern()) + "'";
    }

    @Override
    public ExternalResourceName getLocation(ModuleComponentArtifactMetadata artifact) {
        Map<String, String> attributes = toAttributes(artifact);
        String pattern = getBase().getPath();
        if (artifact.getComponentId() instanceof MavenUniqueSnapshotComponentIdentifier) {
            // The file name has the timestamped version, and the directory the snapshot version
            MavenUniqueSnapshotComponentIdentifier snapshotId = (MavenUniqueSnapshotComponentIdentifier) artifact.getComponentId();
            CoordinatePathSyntax.validate("Snapshot timestamp", snapshotId.getTimestamp());
            pattern = TIMESTAMPED_REVISION.matcher(pattern).replaceFirst("-[" + TIMESTAMPED_REVISION_KEY + "]");
            attributes.put(TIMESTAMPED_REVISION_KEY, snapshotId.getTimestampedVersion());
            attributes.put(PatternHelper.REVISION_KEY, snapshotId.getSnapshotVersion());
        }
        return locate(pattern, attributes);
    }

    @Override
    public ExternalResourceName toVersionListPattern(ModuleIdentifier module, IvyArtifactName artifact) {
        Map<String, String> attributes = toAttributes(module, artifact);
        return locate(getBase().getPath(), attributes);
    }

    @Override
    public ExternalResourceName toModulePath(ModuleIdentifier module) {
        String pattern = getBase().getPath();
        if (!pattern.endsWith(MavenPattern.M2_PATTERN)) {
            throw new UnsupportedOperationException("Cannot locate module for non-maven layout.");
        }
        String metaDataPattern = pattern.substring(0, pattern.length() - MavenPattern.M2_PER_MODULE_PATTERN.length() - 1);
        return locate(metaDataPattern, toAttributes(module));
    }

    @Override
    public ExternalResourceName toModuleVersionPath(ModuleComponentIdentifier componentIdentifier) {
        String pattern = getBase().getPath();
        if (!pattern.endsWith(MavenPattern.M2_PATTERN)) {
            throw new UnsupportedOperationException("Cannot locate module version for non-maven layout.");
        }
        String metaDataPattern = pattern.substring(0, pattern.length() - MavenPattern.M2_PER_MODULE_VERSION_PATTERN.length() - 1);
        return locate(metaDataPattern, toAttributes(componentIdentifier));
    }

    @Override
    protected boolean isGroupSplitIntoPath() {
        return true;
    }

    @Override
    protected String substituteTokens(String pattern, Map<String, String> attributes) {
        String org = attributes.get(PatternHelper.ORGANISATION_KEY);
        if (org != null) {
            attributes.put(PatternHelper.ORGANISATION_KEY, org.replace(".", "/"));
        }
        return super.substituteTokens(pattern, attributes);
    }
}
