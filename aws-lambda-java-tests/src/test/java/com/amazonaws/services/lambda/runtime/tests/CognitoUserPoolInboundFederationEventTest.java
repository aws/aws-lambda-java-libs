/* Copyright 2026 Amazon.com, Inc. or its affiliates. All Rights Reserved. */
package com.amazonaws.services.lambda.runtime.tests;

import com.amazonaws.lambda.thirdparty.com.fasterxml.jackson.databind.JsonNode;
import com.amazonaws.lambda.thirdparty.com.fasterxml.jackson.databind.ObjectMapper;
import com.amazonaws.services.lambda.runtime.events.CognitoUserPoolInboundFederationEvent;
import com.amazonaws.services.lambda.runtime.events.CognitoUserPoolInboundFederationEvent.Attributes;
import com.amazonaws.services.lambda.runtime.serialization.PojoSerializer;
import com.amazonaws.services.lambda.runtime.serialization.factories.JacksonFactory;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collections;

import static org.assertj.core.api.Assertions.assertThat;

public class CognitoUserPoolInboundFederationEventTest {

    @Test
    public void loadsOidcAttributesWithoutIncludingTokensInLogs() {
        CognitoUserPoolInboundFederationEvent event = EventLoader.loadCognitoUserPoolInboundFederationEvent(
                "cognito/cognito_userpool_inbound_federation_oidc.json");

        assertThat(event.getTriggerSource()).isEqualTo("InboundFederation_ExternalProvider");
        assertThat(event.getRequest().getProviderName()).isEqualTo("ExampleProvider");
        Attributes attributes = event.getRequest().getAttributes();
        assertThat(attributes.getTokenResponse()).containsEntry("access_token", "example-token");
        assertThat(attributes.getIdToken()).containsEntry("email_verified", true);
        assertThat(attributes.getUserInfo()).containsEntry("email", "user@example.com");
        assertThat(attributes.getSamlResponse()).isNull();
        assertThat(event.toString()).doesNotContain("example-token");
    }

    @Test
    public void mapsSamlAttributesInTheResponse() throws IOException {
        CognitoUserPoolInboundFederationEvent event = EventLoader.loadCognitoUserPoolInboundFederationEvent(
                "cognito/cognito_userpool_inbound_federation_saml.json");

        Attributes attributes = event.getRequest().getAttributes();
        assertThat(attributes.getSamlResponse()).containsEntry("groups", "Engineering,Sales");
        assertThat(attributes.getTokenResponse()).isNull();
        assertThat(event.getResponse().getUserAttributesToMap()).isEmpty();

        event.getResponse().setUserAttributesToMap(Collections.singletonMap("custom:teams",
                attributes.getSamlResponse().get("groups")));
        JsonNode json = serialise(event);
        assertThat(json.at("/response/userAttributesToMap/custom:teams").asText()).isEqualTo("Engineering,Sales");
        assertThat(json.at("/request/attributes/tokenResponse").isMissingNode()).isTrue();
    }

    @Test
    public void preservesAnEmptyMappingForSocialProviders() throws IOException {
        CognitoUserPoolInboundFederationEvent event = CognitoUserPoolInboundFederationEvent.builder()
                .withRequest(CognitoUserPoolInboundFederationEvent.Request.builder()
                        .withProviderName("Google")
                        .withProviderType("Google")
                        .withAttributes(Attributes.builder().withUserInfo(Collections.emptyMap()).build())
                        .build())
                .withResponse(CognitoUserPoolInboundFederationEvent.Response.builder()
                        .withUserAttributesToMap(Collections.emptyMap()).build())
                .build();

        JsonNode json = serialise(event);
        assertThat(json.at("/request/providerType").asText()).isEqualTo("Google");
        assertThat(json.at("/request/attributes/userInfo").toString()).isEqualTo("{}");
        assertThat(json.at("/response/userAttributesToMap").toString()).isEqualTo("{}");
    }

    private static JsonNode serialise(CognitoUserPoolInboundFederationEvent event) throws IOException {
        PojoSerializer<CognitoUserPoolInboundFederationEvent> serializer =
                JacksonFactory.getInstance().getSerializer(CognitoUserPoolInboundFederationEvent.class);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        serializer.toJson(event, output);
        return new ObjectMapper().readTree(output.toByteArray());
    }
}
