/* Copyright 2026 Amazon.com, Inc. or its affiliates. All Rights Reserved. */
package com.amazonaws.services.lambda.runtime.tests;

import com.amazonaws.lambda.thirdparty.com.fasterxml.jackson.databind.JsonNode;
import com.amazonaws.lambda.thirdparty.com.fasterxml.jackson.databind.ObjectMapper;
import com.amazonaws.services.lambda.runtime.events.KinesisQueueBatchResponse;
import com.amazonaws.services.lambda.runtime.events.KinesisQueueEvent;
import com.amazonaws.services.lambda.runtime.serialization.PojoSerializer;
import com.amazonaws.services.lambda.runtime.serialization.events.LambdaEventSerializers;
import com.amazonaws.services.lambda.runtime.serialization.factories.JacksonFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.assertj.core.api.Assertions.*;

public class KinesisQueueEventTest {

    private static final String FIXTURE = "kinesis/kinesis_queue_event.json";
    private static final String EVENT_SOURCE = "aws:kinesis";
    private static final String EVENT_SOURCE_ARN = "arn:aws:kinesis:us-east-1:123456789012:queue/hbr0ptoeikgx8jfu1";
    private static final String AWS_REGION = "us-east-1";

    @Test
    public void testIsLambdaSupportedEvent() {
        assertThat(LambdaEventSerializers.isLambdaSupportedEvent(KinesisQueueEvent.class.getName())).isTrue();
    }

    @Test
    public void testLoadKinesisQueueEvent() {
        KinesisQueueEvent event = EventLoader.loadKinesisQueueEvent(FIXTURE);
        assertThat(event).isNotNull();
        assertThat(event.getRecords()).hasSize(2);

        KinesisQueueEvent.KinesisQueueEventRecord record = event.getRecords().get(0);
        assertThat(record.getEventSource()).isEqualTo(EVENT_SOURCE);
        assertThat(record.getEventSourceArn()).isEqualTo(EVENT_SOURCE_ARN);
        assertThat(record.getAwsRegion()).isEqualTo(AWS_REGION);

        KinesisQueueEvent.KinesisQueueRecord queueRecord = record.getKinesisQueue();
        assertThat(queueRecord.getRecordId()).isEqualTo("49982e9903957b3a9f01dc81445f50bf");
        assertThat(queueRecord.getReceiptHandle()).isEqualTo("AQEBzbVv...");
        assertThat(queueRecord.getPartitionKey()).isEqualTo("1");
        assertThat(decode(queueRecord.getData())).isEqualTo("Hello from a Kinesis queue");
        assertThat(queueRecord.getApproximateArrivalTimestamp().getTime()).isEqualTo(1795305600123L);
        assertThat(queueRecord.getFirstReceiveTimestamp().getTime()).isEqualTo(1795305600456L);
        assertThat(queueRecord.getReceiveCount()).isEqualTo(1);
    }

    @Test
    public void testLoadKinesisQueueEventOptionalFieldsAbsent() {
        KinesisQueueEvent event = EventLoader.loadKinesisQueueEvent(FIXTURE);

        KinesisQueueEvent.KinesisQueueEventRecord record = event.getRecords().get(1);
        assertThat(record.getEventSource()).isEqualTo(EVENT_SOURCE);
        assertThat(record.getEventSourceArn()).isEqualTo(EVENT_SOURCE_ARN);
        assertThat(record.getAwsRegion()).isEqualTo(AWS_REGION);

        KinesisQueueEvent.KinesisQueueRecord queueRecord = record.getKinesisQueue();
        assertThat(queueRecord.getRecordId()).isEqualTo("7c1f0e5a2b3d4c6e8f9a0b1c2d3e4f50");
        assertThat(queueRecord.getReceiptHandle()).isEqualTo("AQEBexampleReceiptHandle2...");
        assertThat(decode(queueRecord.getData())).isEqualTo("this is a test record");
        assertThat(queueRecord.getPartitionKey()).isNull();
        assertThat(queueRecord.getApproximateArrivalTimestamp()).isNull();
        assertThat(queueRecord.getFirstReceiveTimestamp()).isNull();
        assertThat(queueRecord.getReceiveCount()).isNull();
    }

    @Test
    public void testSerializeDeserializeRoundTrip() throws IOException {
        PojoSerializer<KinesisQueueEvent> serializer = serializer();
        KinesisQueueEvent original = EventLoader.loadKinesisQueueEvent(FIXTURE);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        serializer.toJson(original, output);
        byte[] json = output.toByteArray();

        // wire names and omission of absent optional fields
        JsonNode tree = new ObjectMapper().readTree(json);
        assertThat(tree.has("Records")).isTrue();
        assertThat(tree.has("records")).isFalse();
        JsonNode first = tree.get("Records").get(0);
        assertThat(first.has("eventSourceARN")).isTrue();
        assertThat(first.has("eventSourceArn")).isFalse();
        assertThat(first.get("kinesisQueue").get("data").asText()).isEqualTo("SGVsbG8gZnJvbSBhIEtpbmVzaXMgcXVldWU=");
        assertThat(first.get("kinesisQueue").get("approximateArrivalTimestamp").decimalValue())
                .isEqualByComparingTo("1795305600.123");
        assertThat(first.get("kinesisQueue").get("firstReceiveTimestamp").decimalValue())
                .isEqualByComparingTo("1795305600.456");
        assertThat(first.get("kinesisQueue").get("receiveCount").isInt()).isTrue();
        JsonNode second = tree.get("Records").get(1).get("kinesisQueue");
        assertThat(second.has("partitionKey")).isFalse();
        assertThat(second.has("approximateArrivalTimestamp")).isFalse();
        assertThat(second.has("firstReceiveTimestamp")).isFalse();
        assertThat(second.has("receiveCount")).isFalse();

        KinesisQueueEvent roundTripped = serializer.fromJson(new ByteArrayInputStream(json));
        assertThat(roundTripped).isEqualTo(original);
    }

    @ParameterizedTest(name = "{0} -> {1} ms")
    @CsvSource({
            "1795305600.400, 1795305600400",
            "1795305600.040, 1795305600040",
            "1795305600.009, 1795305600009",
            "1795305600.001, 1795305600001",
            "1795305600,     1795305600000",
    })
    public void testTimestampMillisecondPrecision(String wireSeconds, long expectedMillis) throws IOException {
        PojoSerializer<KinesisQueueEvent> serializer = serializer();
        String json = "{\"Records\":[{\"eventSource\":\"aws:kinesis\","
                + "\"eventSourceARN\":\"" + EVENT_SOURCE_ARN + "\",\"awsRegion\":\"" + AWS_REGION + "\","
                + "\"kinesisQueue\":{\"recordId\":\"id\",\"receiptHandle\":\"rh\",\"data\":\"\","
                + "\"approximateArrivalTimestamp\":" + wireSeconds + ","
                + "\"firstReceiveTimestamp\":" + wireSeconds + "}}]}";

        KinesisQueueEvent event = serializer.fromJson(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
        KinesisQueueEvent.KinesisQueueRecord queueRecord = event.getRecords().get(0).getKinesisQueue();
        assertThat(queueRecord.getApproximateArrivalTimestamp().getTime()).isEqualTo(expectedMillis);
        assertThat(queueRecord.getFirstReceiveTimestamp().getTime()).isEqualTo(expectedMillis);

        // serializing back yields the same instant in epoch seconds
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        serializer.toJson(event, output);
        JsonNode serialized = new ObjectMapper().readTree(output.toByteArray())
                .get("Records").get(0).get("kinesisQueue");
        BigDecimal expectedSeconds = BigDecimal.valueOf(expectedMillis, 3);
        assertThat(serialized.get("approximateArrivalTimestamp").decimalValue()).isEqualByComparingTo(expectedSeconds);
        assertThat(serialized.get("firstReceiveTimestamp").decimalValue()).isEqualByComparingTo(expectedSeconds);
    }

    @Test
    public void testBatchResponseSerialization() throws IOException {
        // Response types are not registered in LambdaEventSerializers, so the runtime client serializes them
        // with the default JacksonFactory serializer (see EventHandlerLoader#getSerializer).
        assertThat(LambdaEventSerializers.isLambdaSupportedEvent(KinesisQueueBatchResponse.class.getName())).isFalse();

        KinesisQueueBatchResponse response = KinesisQueueBatchResponse.builder()
                .withBatchItemFailures(Collections.singletonList(KinesisQueueBatchResponse.BatchItemFailure.builder()
                        .withItemIdentifier("49982e9903957b3a9f01dc81445f50bf")
                        .build()))
                .build();

        PojoSerializer<KinesisQueueBatchResponse> serializer =
                JacksonFactory.getInstance().getSerializer(KinesisQueueBatchResponse.class);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        serializer.toJson(response, output);

        assertThat(new String(output.toByteArray(), StandardCharsets.UTF_8))
                .isEqualTo("{\"batchItemFailures\":[{\"itemIdentifier\":\"49982e9903957b3a9f01dc81445f50bf\"}]}");
    }

    private static PojoSerializer<KinesisQueueEvent> serializer() {
        return LambdaEventSerializers.serializerFor(KinesisQueueEvent.class, ClassLoader.getSystemClassLoader());
    }

    private static String decode(ByteBuffer data) {
        ByteBuffer view = data.asReadOnlyBuffer();
        byte[] bytes = new byte[view.remaining()];
        view.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
