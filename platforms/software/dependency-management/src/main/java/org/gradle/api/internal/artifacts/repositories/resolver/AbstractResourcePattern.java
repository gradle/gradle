/*
 * Copyright 2013 the original author or authors.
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

import com.google.common.base.Strings;
import com.google.common.collect.ImmutableSet;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.artifacts.ModuleIdentifier;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.internal.artifacts.repositories.PatternHelper;
import org.gradle.internal.component.external.model.ModuleComponentArtifactMetadata;
import org.gradle.internal.component.model.IvyArtifactName;
import org.gradle.internal.resource.ExternalResourceName;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

abstract class AbstractResourcePattern implements ResourcePattern {
    public static final String CLASSIFIER_KEY = "classifier";
    private static final Pattern PATH_PARAMETERS = Pattern.compile(";[^/]*");
    private static final Set<String> MODULE_VERSION_TOKENS = ImmutableSet.of(
        PatternHelper.ORGANISATION_KEY,
        PatternHelper.ORGANISATION_KEY2,
        PatternHelper.ORGANISATION_PATH_KEY,
        PatternHelper.MODULE_KEY,
        PatternHelper.ARTIFACT_KEY,
        PatternHelper.REVISION_KEY
    );
    private final ExternalResourceName pattern;
    private final boolean revisionIsOptional;
    private final boolean organisationIsOptional;
    private final boolean artifactIsOptional;
    private final boolean classifierIsOptional;
    private final boolean extensionIsOptional;
    private final boolean typeIsOptional;
    private final boolean groupIsSplitIntoPath;
    @Nullable
    private ExternalResourceName rootPath;

    public AbstractResourcePattern(String pattern) {
        this(new ExternalResourceName(pattern));
    }

    public AbstractResourcePattern(URI baseUri, String pattern) {
        this(new ExternalResourceName(baseUri, pattern));
    }

    private AbstractResourcePattern(ExternalResourceName pattern) {
        this.pattern = pattern;
        this.revisionIsOptional = isOptionalToken(PatternHelper.REVISION_KEY);
        this.organisationIsOptional = isOptionalToken(PatternHelper.ORGANISATION_KEY, PatternHelper.ORGANISATION_KEY2);
        this.artifactIsOptional = isOptionalToken(PatternHelper.ARTIFACT_KEY);
        this.classifierIsOptional = isOptionalToken(CLASSIFIER_KEY);
        this.extensionIsOptional = isOptionalToken(PatternHelper.EXT_KEY);
        this.typeIsOptional = isOptionalToken(PatternHelper.TYPE_KEY);
        this.groupIsSplitIntoPath = pattern.getPath().contains(PatternHelper.getTokenString(PatternHelper.ORGANISATION_PATH_KEY));
    }

    @Override
    public String getPattern() {
        // Replace encoded [] with plain variants, since we are using them with a special meaning here.
        return pattern.getCacheKey().replace("%5B", "[").replace("%5D", "]");
    }

    protected ExternalResourceName getBase() {
        return pattern;
    }

    @Override
    public ExternalResourceName toRootPath() {
        // Not computed in the constructor, as it fails for a pattern that designates a location above its root
        ExternalResourceName result = rootPath;
        if (result == null) {
            result = computeRootPath();
            rootPath = result;
        }
        return result;
    }

    private ExternalResourceName computeRootPath() {
        String path = pattern.getPath();
        int firstToken = path.indexOf('[');
        int firstVariable = firstToken < 0 ? path.length() : firstToken;
        // Parentheses only delimit an optional part when they enclose a token, otherwise they are literal characters, for example in the URL of the repository
        int optionalPart = path.lastIndexOf('(', firstVariable);
        if (optionalPart >= 0 && path.indexOf(')', optionalPart) > firstVariable) {
            firstVariable = optionalPart;
        }
        String directory = path.substring(0, path.lastIndexOf('/', firstVariable) + 1);
        return pattern.getRoot().resolve(directory);
    }

    /**
     * Substitutes the given values into the given pattern, and resolves the result against the root of this pattern.
     *
     * @throws InvalidUserDataException when a value is not valid as an element of a path, or when the result is outside the root path of this pattern.
     */
    protected ExternalResourceName locate(String pattern, Map<String, String> attributes) {
        validate(pattern, attributes);
        String path = substituteTokens(pattern, attributes);
        // The validation above is what keeps a location in the repository. This protects against a value that would not be validated.
        if (!isInRepository(path)) {
            throw new InvalidUserDataException(String.format("Cannot use location '%s' as it is outside the root '%s' of %s.", path, toRootPath().getDisplayName(), this));
        }
        return getBase().getRoot().resolve(path);
    }

    private boolean isInRepository(String path) {
        try {
            ExternalResourceName root = toRootPath();
            if (!getBase().getRoot().resolve(path).isSameOrDescendantOf(root)) {
                return false;
            }
            // Some servers remove the parameters of a path element before they handle '..', so that '..;x' designates the parent directory
            // The root is handled the same way, as the URL of the repository can have parameters
            return path.indexOf(';') < 0 || withoutPathParameters(path).isSameOrDescendantOf(withoutPathParameters(root.getPath()));
        } catch (IllegalArgumentException e) {
            // The path designates a location above the root of the host
            return false;
        }
    }

    private ExternalResourceName withoutPathParameters(String path) {
        return getBase().getRoot().resolve(PATH_PARAMETERS.matcher(path).replaceAll(""));
    }

    /**
     * Validates the values that the given pattern uses. A value that has no token in the pattern is not part of the location.
     */
    private void validate(String pattern, Map<String, String> attributes) {
        if (hasToken(pattern, PatternHelper.ORGANISATION_KEY) || hasToken(pattern, PatternHelper.ORGANISATION_KEY2) || hasToken(pattern, PatternHelper.ORGANISATION_PATH_KEY)) {
            String group = attributes.get(PatternHelper.ORGANISATION_KEY);
            if (isGroupSplitIntoPath()) {
                CoordinatePathSyntax.validateDotSeparatedGroup("Group", group);
            } else {
                CoordinatePathSyntax.validate("Group", group);
            }
        }
        validate(pattern, attributes, PatternHelper.MODULE_KEY, "Module name");
        validate(pattern, attributes, PatternHelper.REVISION_KEY, "Version");
        validate(pattern, attributes, PatternHelper.ARTIFACT_KEY, "Artifact name");
        validate(pattern, attributes, PatternHelper.TYPE_KEY, "Artifact type");
        validate(pattern, attributes, PatternHelper.EXT_KEY, "Artifact extension");
        validate(pattern, attributes, CLASSIFIER_KEY, "Artifact classifier");
    }

    private static void validate(String pattern, Map<String, String> attributes, String key, String description) {
        if (hasToken(pattern, key)) {
            CoordinatePathSyntax.validate(description, attributes.get(key));
        }
    }

    private static boolean hasToken(String pattern, String key) {
        return pattern.contains(PatternHelper.getTokenString(key));
    }

    /**
     * Returns true when this pattern turns the dots of the group into path separators.
     */
    protected boolean isGroupSplitIntoPath() {
        return groupIsSplitIntoPath;
    }

    /**
     * Returns the directory that holds the files of a module version, that is, the pattern up to its last {@code /}.
     *
     * <p>The last {@code /} only separates a directory from a file name when the file name part names a file of the module,
     * so it must contain a non-optional {@code [artifact]} or {@code [module]} token.
     * In the directory part, {@code [artifact]} stands for the module name.
     *
     * @throws UnsupportedOperationException when this pattern cannot address a module version directory
     */
    @Override
    public ExternalResourceName toModuleVersionPath(ModuleComponentIdentifier componentIdentifier) {
        String path = pattern.getPath();
        int lastSlash = path.lastIndexOf('/');
        if (lastSlash < 0
            || isInOptionalPart(path, lastSlash)
            || !(hasRequiredToken(path, lastSlash + 1, PatternHelper.ARTIFACT_KEY) || hasRequiredToken(path, lastSlash + 1, PatternHelper.MODULE_KEY))) {
            throw new UnsupportedOperationException("Cannot determine the module version directory for " + this
                + ": the file name part of the pattern must contain a non-optional "
                + PatternHelper.getTokenString(PatternHelper.ARTIFACT_KEY) + " or " + PatternHelper.getTokenString(PatternHelper.MODULE_KEY) + " token.");
        }
        String directoryPattern = path.substring(0, lastSlash);
        String undefinedToken = findUndefinedRequiredToken(directoryPattern);
        if (undefinedToken != null) {
            throw new UnsupportedOperationException("Cannot determine the module version directory for " + this
                + ": the directory part of the pattern contains the " + undefinedToken + " token, which a module version does not define.");
        }
        Map<String, String> attributes = toAttributes(componentIdentifier);
        attributes.put(PatternHelper.ARTIFACT_KEY, componentIdentifier.getModule());
        return locate(directoryPattern, attributes);
    }

    /**
     * Returns the first non-optional token of the given directory pattern that a module version does not define, if any.
     * Such a token would otherwise be left as it is in the directory.
     */
    @Nullable
    private static String findUndefinedRequiredToken(String directoryPattern) {
        for (int start = directoryPattern.indexOf('['); start >= 0; start = directoryPattern.indexOf('[', start + 1)) {
            int end = directoryPattern.indexOf(']', start);
            if (end < 0) {
                return null;
            }
            String token = directoryPattern.substring(start + 1, end);
            if (!MODULE_VERSION_TOKENS.contains(token) && !isInOptionalPart(directoryPattern, start)) {
                return PatternHelper.getTokenString(token);
            }
        }
        return null;
    }

    private static boolean hasRequiredToken(String path, int fromIndex, String token) {
        String tokenString = PatternHelper.getTokenString(token);
        for (int i = path.indexOf(tokenString, fromIndex); i >= 0; i = path.indexOf(tokenString, i + 1)) {
            if (!isInOptionalPart(path, i)) {
                return true;
            }
        }
        return false;
    }

    protected String substituteTokens(String pattern, Map<String, String> attributes) {
        return PatternHelper.substituteTokens(pattern, attributes);
    }

    protected Map<String, String> toAttributes(ModuleComponentArtifactMetadata artifact) {
        Map<String, String> attributes = toAttributes(artifact.getId().getComponentIdentifier());
        attributes.putAll(toAttributes(artifact.getName()));
        return attributes;
    }

    protected Map<String, String> toAttributes(ModuleIdentifier module, IvyArtifactName ivyArtifactName) {
        Map<String, String> attributes = toAttributes(module);
        attributes.putAll(toAttributes(ivyArtifactName));
        return attributes;
    }

    protected Map<String, String> toAttributes(IvyArtifactName ivyArtifact) {
        HashMap<String, String> attributes = new HashMap<>();
        attributes.put(PatternHelper.ARTIFACT_KEY, ivyArtifact.getName());
        attributes.put(PatternHelper.TYPE_KEY, ivyArtifact.getType());
        attributes.put(PatternHelper.EXT_KEY, ivyArtifact.getExtension());
        attributes.put(CLASSIFIER_KEY, ivyArtifact.getClassifier());
        return attributes;
    }

    protected Map<String, String> toAttributes(ModuleIdentifier module) {
        HashMap<String, String> attributes = new HashMap<>();
        attributes.put(PatternHelper.ORGANISATION_KEY, module.getGroup());
        attributes.put(PatternHelper.MODULE_KEY, module.getName());
        return attributes;
    }

    protected Map<String, String> toAttributes(ModuleComponentIdentifier componentIdentifier) {
        HashMap<String, String> attributes = new HashMap<>();
        attributes.put(PatternHelper.ORGANISATION_KEY, componentIdentifier.getGroup());
        attributes.put(PatternHelper.MODULE_KEY, componentIdentifier.getModule());
        attributes.put(PatternHelper.REVISION_KEY, componentIdentifier.getVersion());
        return attributes;
    }

    @Override
    public boolean isComplete(ModuleIdentifier moduleIdentifier) {
        return isValidSubstitute(moduleIdentifier.getName(), false)
            && isValidSubstitute(moduleIdentifier.getGroup(), organisationIsOptional);
    }

    @Override
    public boolean isComplete(ModuleComponentIdentifier componentIdentifier) {
        return isValidSubstitute(componentIdentifier.getModule(), false)
            && isValidSubstitute(componentIdentifier.getGroup(), organisationIsOptional)
            && isValidSubstitute(componentIdentifier.getVersion(), revisionIsOptional);
    }

    @Override
    public boolean isComplete(ModuleComponentArtifactMetadata artifactIdentifier) {
        IvyArtifactName artifactName = artifactIdentifier.getName();
        ModuleComponentIdentifier componentIdentifier = artifactIdentifier.getId().getComponentIdentifier();
        return isValidSubstitute(componentIdentifier.getModule(), false)
            && isValidSubstitute(componentIdentifier.getGroup(), organisationIsOptional)
            && isValidSubstitute(componentIdentifier.getVersion(), revisionIsOptional)
            && isValidSubstitute(artifactName.getName(), artifactIsOptional)
            && isValidSubstitute(artifactName.getClassifier(), classifierIsOptional)
            && isValidSubstitute(artifactName.getExtension(), extensionIsOptional)
            && isValidSubstitute(artifactName.getType(), typeIsOptional);
    }

    private boolean isValidSubstitute(@Nullable String candidate, boolean optional) {
        if (Strings.isNullOrEmpty(candidate)) {
            return optional;
        }
        return !candidate.startsWith("${");
    }

    private boolean isOptionalToken(String... tokenVariants) {
        String patternString = pattern.getPath();
        int tokenIndex = -1;
        for (String token : tokenVariants) {
            tokenIndex = patternString.indexOf("[" + token + "]");
            if (tokenIndex != -1) {
                break;
            }
        }
        if (tokenIndex == -1) {
            return true;
        }

        return isInOptionalPart(patternString, tokenIndex);
    }

    private static boolean isInOptionalPart(String patternString, int index) {
        int optionalOpen = 0;
        for (int i = 0; i < index; i++) {
            char nextChar = patternString.charAt(i);
            if (nextChar == '(') {
                optionalOpen++;
            } else if (nextChar == ')') {
                optionalOpen = Math.max(0, optionalOpen - 1);
            }
        }
        return optionalOpen > 0;
    }
}
