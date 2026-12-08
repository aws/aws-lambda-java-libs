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

import java.nio.ByteBuffer;
import java.util.Date;
import java.util.List;

/**
 * Represents an event that Lambda sends to a function when an event source mapping reads records from an
 * Amazon Kinesis queue.
 *
 * <p>To report partial batch failures, return a {@link KinesisQueueBatchResponse}.</p>
 *
 * <p>Unlike {@link KinesisQueueBatchResponse}, this class does not implement {@link java.io.Serializable}, because
 * {@code KinesisQueueRecord.data} is a {@link ByteBuffer}, which is not serializable.</p>
 *
 * @see KinesisQueueBatchResponse
 * @see <a href="https://docs.aws.amazon.com/lambda/latest/dg/with-kinesis-queue.html">Using Lambda with Kinesis
 * queues</a>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder(setterPrefix = "with")
public class KinesisQueueEvent {

    /**
     * The records in this batch. Serialized as {@code Records}.
     */
    private List<KinesisQueueEventRecord> records;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder(setterPrefix = "with")
    public static class KinesisQueueEventRecord {

        /**
         * The AWS service from which the record originated. Always {@code aws:kinesis}. Use
         * {@code eventSourceArn} ({@code :queue/}) to tell a queue from a stream.
         */
        private String eventSource;

        /**
         * The ARN of the Kinesis queue. Serialized as {@code eventSourceARN}.
         */
        private String eventSourceArn;

        /**
         * The AWS region of the Kinesis queue.
         */
        private String awsRegion;

        /**
         * The queue record.
         */
        private KinesisQueueRecord kinesisQueue;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder(setterPrefix = "with")
    public static class KinesisQueueRecord {

        /**
         * The unique identifier of the record. Use this value as
         * {@code batchItemFailures[].itemIdentifier} to report the record as failed.
         */
        private String recordId;

        /**
         * The receipt handle for this receive of the record.
         */
        private String receiptHandle;

        /**
         * The partition key of the record, or {@code null} if the record has none.
         */
        private String partitionKey;

        /**
         * The record payload. Base64-encoded on the wire; decoded into the raw bytes here.
         *
         * <p>{@code ByteBuffer}s are stateful. Use {@link ByteBuffer#asReadOnlyBuffer()} to read the data
         * without changing its {@code position} for other readers.</p>
         *
         * <p>{@code equals} and {@code hashCode} include this buffer and depend on its current {@code position}.
         * Read from {@code asReadOnlyBuffer()} if you compare records or store them in hash-based collections.</p>
         */
        private ByteBuffer data;

        /**
         * The approximate time that the record was added to the queue, or {@code null} if absent.
         * Epoch seconds on the wire, with millisecond precision.
         */
        private Date approximateArrivalTimestamp;

        /**
         * The time that the record was first received from the queue, or {@code null} if absent.
         * Epoch seconds on the wire, with millisecond precision.
         */
        private Date firstReceiveTimestamp;

        /**
         * The number of times the record has been received from the queue, or {@code null} if absent.
         */
        private Integer receiveCount;
    }
}
