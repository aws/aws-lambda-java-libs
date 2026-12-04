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
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * Function response type to report batch item failures for {@link KinesisQueueEvent}.
 *
 * <p>Applies only when the event source mapping's {@code FunctionResponseTypes} includes
 * {@code ReportBatchItemFailures}. Add one {@link BatchItemFailure} per failed record and set its
 * {@code itemIdentifier} to that record's {@link KinesisQueueEvent.KinesisQueueRecord} {@code recordId}.
 * Serialized as {@code {"batchItemFailures":[{"itemIdentifier":"..."}]}}. If the function throws an exception
 * or returns an invalid response, the whole batch is treated as failed.</p>
 *
 * @see <a href="https://docs.aws.amazon.com/lambda/latest/dg/with-kinesis-queue.html">Using Lambda with Kinesis
 * queues</a>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(setterPrefix = "with")
public class KinesisQueueBatchResponse implements Serializable {

    private static final long serialVersionUID = 4335171298061975901L;

    /**
     * A list of records that failed processing. These records will be retried.
     */
    private List<BatchItemFailure> batchItemFailures;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder(setterPrefix = "with")
    public static class BatchItemFailure implements Serializable {

        private static final long serialVersionUID = 485074135231001988L;

        /**
         * The recordId of the record that failed processing
         */
        String itemIdentifier;
    }
}
