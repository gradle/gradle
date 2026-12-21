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

package org.gradle.api.internal.artifacts.repositories;

import org.gradle.api.InvalidUserCodeException;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.artifacts.repositories.UrlArtifactRepository;
import org.gradle.api.internal.file.FileResolver;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.internal.deprecation.Documentation;
import org.gradle.internal.uri.UriDisplay;
import org.gradle.internal.service.scopes.Scope;
import org.gradle.internal.service.scopes.ServiceScope;
import org.gradle.internal.verifier.HttpRedirectVerifier;
import org.gradle.internal.verifier.HttpRedirectVerifierFactory;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import javax.inject.Inject;
import java.net.URI;
import java.util.Objects;
import java.util.function.Supplier;

public class DefaultUrlArtifactRepository {

    private final Property<URI> url;
    private final Property<Boolean> allowInsecureProtocol;
    private final FileResolver fileResolver;
    private final ProviderFactory providerFactory;
    private final String repositoryType;
    private final Supplier<String> displayNameSupplier;
    private @Nullable URI resolvedUrl;
    private @Nullable URI urlSeenByLastCheck;

    DefaultUrlArtifactRepository(
        FileResolver fileResolver,
        ObjectFactory objectFactory,
        ProviderFactory providerFactory,
        final String repositoryType,
        final Supplier<String> displayNameSupplier
    ) {
        this.fileResolver = fileResolver;
        this.providerFactory = providerFactory;
        this.repositoryType = repositoryType;
        this.displayNameSupplier = displayNameSupplier;
        this.url = objectFactory.property(URI.class);
        this.allowInsecureProtocol = objectFactory.property(Boolean.class).convention(false);
    }

    public Property<URI> getUrl() {
        return url;
    }

    public void setUrl(@Nullable URI url) {
        this.url.set(url);
    }

    public void setUrl(@Nullable Object url) {
        if (url == null) {
            this.url.set((URI) null);
        } else {
            this.url.set(providerFactory.provider(() -> resolve(url)));
        }
    }

    private URI resolve(Object url) {
        // We must always resolve the URL in case the backing Object is live/mutable
        // However, we always try to return the same URI instance if the backing object hasn't changed
        URI latestUrl = fileResolver.resolveUri(url);
        URI previousUrl = resolvedUrl;
        if (latestUrl.equals(previousUrl)) {
            return previousUrl;
        }
        resolvedUrl = latestUrl;
        return latestUrl;
    }

    /**
     * Whether the URL changed since the previous call. The URL can be changed through its property,
     * without a setter that invalidates the state derived from it.
     */
    boolean isUrlChangedSinceLastCheck() {
        URI current = url.getOrNull();
        boolean changed = !Objects.equals(current, urlSeenByLastCheck);
        urlSeenByLastCheck = current;
        return changed;
    }

    public Property<Boolean> getAllowInsecureProtocol() {
        return allowInsecureProtocol;
    }

    @NonNull
    public URI validateUrl() {
        URI rootUri = url.getOrNull();
        if (rootUri == null) {
            throw new InvalidUserDataException(String.format(
                "You must specify a URL for a %s repository.",
                repositoryType
            ));
        }
        return rootUri;
    }

    private void throwExceptionDueToInsecureProtocol() throws InvalidUserCodeException {
        throw insecureProtocolFailure(
            "Using insecure protocols with repositories, without explicit opt-in, is unsupported.",
            String.format("Switch %s repository '%s' to redirect to a secure protocol (like HTTPS) or allow insecure protocols.", repositoryType, displayNameSupplier.get())
        );
    }

    private void throwExceptionDueToInsecureRedirect(@Nullable URI redirectFrom, URI redirectLocation) throws InvalidUserCodeException {
        final String contextualAdvice;
        if (redirectFrom != null) {
            contextualAdvice = String.format(
                " '%s' is redirecting to '%s'. ",
                UriDisplay.maskUserInfo(redirectFrom),
                UriDisplay.maskUserInfo(redirectLocation)
            );
        } else {
            contextualAdvice = "";
        }
        throw insecureProtocolFailure(
            "Redirecting from secure protocol to insecure protocol, without explicit opt-in, is unsupported." + contextualAdvice,
            String.format("Switch %s repository '%s' to redirect to a secure protocol (like HTTPS) or allow insecure protocols. ", repositoryType, displayNameSupplier.get())
        );
    }

    private static InvalidUserCodeException insecureProtocolFailure(String message, String firstResolution) {
        InvalidUserCodeException failure = new InvalidUserCodeException(message);
        failure.addResolution(firstResolution);
        failure.addResolution(Documentation.dslReference(UrlArtifactRepository.class, "allowInsecureProtocol").getConsultDocumentationMessage());
        return failure;
    }

    HttpRedirectVerifier createRedirectVerifier() {
        return createRedirectVerifier(url.getOrNull());
    }

    /**
     * Builds the verifier against a specific URL rather than the declared one, for repositories
     * whose requests go somewhere else — a Maven mirror rewrites the URL, and it is the URL
     * actually contacted that has to be secure.
     */
    HttpRedirectVerifier createRedirectVerifier(@Nullable URI uri) {
        return HttpRedirectVerifierFactory
            .create(
                uri,
                allowInsecureProtocol.get(),
                this::throwExceptionDueToInsecureProtocol,
                redirection -> throwExceptionDueToInsecureRedirect(uri, redirection)
            );
    }

    @ServiceScope(Scope.Project.class)
    public static class Factory {
        private final FileResolver fileResolver;
        private final ObjectFactory objectFactory;
        private final ProviderFactory providerFactory;

        @Inject
        public Factory(FileResolver fileResolver, ObjectFactory objectFactory, ProviderFactory providerFactory) {
            this.fileResolver = fileResolver;
            this.objectFactory = objectFactory;
            this.providerFactory = providerFactory;
        }

        DefaultUrlArtifactRepository create(String repositoryType, Supplier<String> displayNameSupplier) {
            return new DefaultUrlArtifactRepository(fileResolver, objectFactory, providerFactory, repositoryType, displayNameSupplier);
        }
    }
}
