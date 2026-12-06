package com.amazonaws.services.lambda.runtime.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class KinesisAnalyticsInputPreprocessingResponseTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void testSerializeAndDeserializeWithMetadataPartitionKeys() throws Exception {
        Map<String, String> partitionKeys = new LinkedHashMap<>();
        partitionKeys.put("customerId", "12345");
        partitionKeys.put("year", "2026");

        KinesisAnalyticsInputPreprocessingResponse.Record.Metadata metadata =
                new KinesisAnalyticsInputPreprocessingResponse.Record.Metadata(partitionKeys);
        KinesisAnalyticsInputPreprocessingResponse.Record record =
                new KinesisAnalyticsInputPreprocessingResponse.Record(
                        "rec-1",
                        KinesisAnalyticsInputPreprocessingResponse.Result.Ok,
                        ByteBuffer.wrap("Hello World".getBytes(StandardCharsets.UTF_8)),
                        metadata
                );
        KinesisAnalyticsInputPreprocessingResponse response =
                new KinesisAnalyticsInputPreprocessingResponse(Collections.singletonList(record));

        String json = objectMapper.writeValueAsString(response);
        KinesisAnalyticsInputPreprocessingResponse deserialized =
                objectMapper.readValue(json, KinesisAnalyticsInputPreprocessingResponse.class);

        assertNotNull(deserialized.getRecords());
        assertEquals(1, deserialized.getRecords().size());
        KinesisAnalyticsInputPreprocessingResponse.Record outRecord = deserialized.getRecords().get(0);
        assertEquals("rec-1", outRecord.getRecordId());
        assertEquals(KinesisAnalyticsInputPreprocessingResponse.Result.Ok, outRecord.getResult());
        assertNotNull(outRecord.getMetadata());
        assertEquals("12345", outRecord.getMetadata().getPartitionKeys().get("customerId"));
        assertEquals("2026", outRecord.getMetadata().getPartitionKeys().get("year"));
    }

    @Test
    void testBackwardCompatibilityWithoutMetadata() throws Exception {
        String json = "{\"records\":[{\"recordId\":\"rec-2\",\"result\":\"Ok\",\"data\":\"SGVsbG8=\"}]}";
        KinesisAnalyticsInputPreprocessingResponse deserialized =
                objectMapper.readValue(json, KinesisAnalyticsInputPreprocessingResponse.class);

        assertEquals(1, deserialized.getRecords().size());
        assertNull(deserialized.getRecords().get(0).getMetadata());
    }
}
