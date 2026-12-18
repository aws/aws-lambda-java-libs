/*
 * Copyright 2026 Amazon.com, Inc. or its affiliates. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"). You may not use this file except in compliance with
 * the License. A copy of the License is located at
 *
 * http://aws.amazon.com/apache2.0
 *
 * or in the "license" file accompanying this file. This file is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions
 * and limitations under the License.
 */

package com.amazonaws.services.lambda.runtime.events;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.util.Map;

/**
 * An Amazon Cognito user pool
 * <a href="https://docs.aws.amazon.com/cognito/latest/developerguide/user-pool-lambda-inbound-federation.html">inbound federation trigger</a>.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@ToString(callSuper = true)
public class CognitoUserPoolInboundFederationEvent extends CognitoUserPoolEvent {

    private Request request;
    private Response response;

    @Builder(setterPrefix = "with")
    public CognitoUserPoolInboundFederationEvent(
            String version,
            String triggerSource,
            String region,
            String userPoolId,
            String userName,
            CallerContext callerContext,
            Request request,
            Response response) {
        super(version, triggerSource, region, userPoolId, userName, callerContext);
        this.request = request;
        this.response = response;
    }

    @AllArgsConstructor
    @Builder(setterPrefix = "with")
    @Data
    @NoArgsConstructor
    public static class Request {
        private String providerName;
        private String providerType;
        private Attributes attributes;
    }

    /**
     * OIDC and social providers supply token and profile data. SAML providers supply only samlResponse.
     */
    @AllArgsConstructor
    @Builder(setterPrefix = "with")
    @Data
    @NoArgsConstructor
    @ToString(onlyExplicitlyIncluded = true)
    public static class Attributes {
        private Map<String, Object> tokenResponse;
        private Map<String, Object> idToken;
        private Map<String, Object> userInfo;
        private Map<String, String> samlResponse;
    }

    @AllArgsConstructor
    @Builder(setterPrefix = "with")
    @Data
    @NoArgsConstructor
    public static class Response {
        /**
         * An empty map retains all original attributes. A non-empty map must include every attribute to retain.
         */
        private Map<String, String> userAttributesToMap;
    }
}
