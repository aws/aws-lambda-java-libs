/*
Copyright Amazon.com, Inc. or its affiliates. All Rights Reserved.
SPDX-License-Identifier: Apache-2.0
*/

package com.amazonaws.services.lambda.runtime.api.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.io.ByteArrayOutputStream;
import java.io.IOError;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.amazonaws.services.lambda.runtime.api.client.runtimeapi.LambdaRuntimeApiClientImpl;
import com.amazonaws.services.lambda.runtime.api.client.runtimeapi.LambdaRuntimeClientMaxRetriesExceededException;
import com.amazonaws.services.lambda.runtime.api.client.runtimeapi.dto.InvocationRequest;
import com.amazonaws.services.lambda.runtime.api.client.util.ConcurrencyConfig;
import com.amazonaws.services.lambda.runtime.api.client.util.EnvReader;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.api.client.logging.LambdaContextLogger;
import com.amazonaws.services.lambda.runtime.logging.LogFormat;
import com.amazonaws.services.lambda.runtime.logging.LogLevel;
import software.amazon.awssdk.utilslite.SdkInternalThreadLocal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class AWSLambdaTest {

    private static final String CONCURRENT_TRACE_ID_KEY = "AWS_LAMBDA_X_TRACE_ID";

    private static class SampleHandler implements RequestHandler<Map<String, String>, String> {
        public static final String ADD_ENTRY_TO_MAP_ID_OP_MODE = "ADD_ENTRY_TO_MAP_ID";
        public static final String FAIL_IMMEDIATELY_OP_MODE = "FAIL_IMMEDIATELY";

        public static final int nOfIterations = 10;
        public static final int perIterationDelayMS = 10;
        public static Map<String, Integer> hashMap = new ConcurrentHashMap<String, Integer>();
        public static AtomicInteger globalCounter = new AtomicInteger();

        public static void resetStaticFields() {
            hashMap.clear();
            globalCounter = new AtomicInteger();
        }

        private static void addEntryToMapImplementation(String name) {
            int i = 0;
            while (i++ < nOfIterations) {
                hashMap.put(name, hashMap.getOrDefault(name, 0) + 1);
                globalCounter.incrementAndGet();
                try {
                    Thread.sleep(perIterationDelayMS);
                } catch (InterruptedException e) {
                }
            }
        }

        @Override
        public String handleRequest(Map<String, String> event, Context context) {
            // Thread.currentThread().getId() instead of Thread.currentThread().getName() when upgrading JAVA
            String name = "Thread " + Thread.currentThread().getName();
            String opMode = event.get("id");

            switch (opMode) {
                case ADD_ENTRY_TO_MAP_ID_OP_MODE:
                    addEntryToMapImplementation(name);
                    break;
                case FAIL_IMMEDIATELY_OP_MODE:
                    String[] sArr = {};
                    return sArr[1];
                default:
                    break;
            }

            return name;
        }
    }

    // Handler for testing SdkInternalThreadLocal trace ID functionality in concurrent scenarios
    private static class SdkInternalThreadLocalTraceIdHandler implements RequestHandler<Map<String, String>, String> {
        public static final String CAPTURE_TRACE_ID_OP_MODE = "CAPTURE_TRACE_ID";
        public static final int nOfIterations = 5;
        public static final int perIterationDelayMS = 20;
        public static CountDownLatch cdl = new CountDownLatch(1);
        public static CountDownLatch readyLatch = null;
        
        public static Map<String, String> capturedTraceIds = new ConcurrentHashMap<>();

        public static void resetStaticFields() {
            capturedTraceIds.clear();
            cdl = new CountDownLatch(1);
            readyLatch = null;
        }

        @Override
        public String handleRequest(Map<String, String> event, Context context) {
            readyLatch.countDown();
            try {
                cdl.await();
            } catch (InterruptedException e) {
                e.printStackTrace();
            }

            String threadName = Thread.currentThread().getName();
            String opMode = event.get("id");
            
            if (CAPTURE_TRACE_ID_OP_MODE.equals(opMode)) {
                // Capture the SdkInternalThreadLocal trace ID for this thread
                String traceId = SdkInternalThreadLocal.get(CONCURRENT_TRACE_ID_KEY);
                if (traceId != null) {
                    capturedTraceIds.put(threadName, traceId);
                }
                
                // Simulate some work with delays to ensure concurrent execution
                for (int i = 0; i < nOfIterations; i++) {
                    try {
                        Thread.sleep(perIterationDelayMS);
                        // Re-check SdkInternalThreadLocal during processing to ensure it's consistent
                        String currentTraceId = SdkInternalThreadLocal.get(CONCURRENT_TRACE_ID_KEY);
                        if (currentTraceId != null && !currentTraceId.equals(traceId)) {
                            throw new RuntimeException("SdkInternalThreadLocal trace ID changed during processing!");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            
            return threadName;
        }
    }

    @Mock
    private LambdaRuntimeApiClientImpl runtimeClient;

    @Mock
    private LambdaContextLogger lambdaLogger;
 
    @Mock
    private EnvReader envReader;
    
    @Mock
    private ConcurrencyConfig concurrencyConfig;

    private LambdaRequestHandler lambdaRequestHandler = new LambdaRequestHandler() {
        private SampleHandler sHandler = new SampleHandler();

        @Override
        public ByteArrayOutputStream call(InvocationRequest request) throws Error, Exception {
            HashMap<String, String> eventMap = new HashMap<String,String>();
            eventMap.put("id", request.getId());
            String outStr = sHandler.handleRequest(eventMap, null);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            output.write(outStr.getBytes());
            return output;
        }
    };

    private LambdaRequestHandler SdkInternalThreadLocalRequestHandler = new LambdaRequestHandler() {
        private SdkInternalThreadLocalTraceIdHandler SdkInternalThreadLocalHandler = new SdkInternalThreadLocalTraceIdHandler();

        @Override
        public ByteArrayOutputStream call(InvocationRequest request) throws Error, Exception {
            HashMap<String, String> eventMap = new HashMap<>();
            eventMap.put("id", request.getId());
            String outStr = SdkInternalThreadLocalHandler.handleRequest(eventMap, null);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            output.write(outStr.getBytes());
            return output;
        }
    };

    private static InvocationRequest getFakeInvocationRequest(String id) {
        InvocationRequest request = new InvocationRequest();
        request.setId(id);
        request.setDeadlineTimeInMs(Long.MAX_VALUE);
        request.setContent("".getBytes());
        return request;
    }

    private static InvocationRequest getFakeInvocationRequest(String id, String traceId) {
        InvocationRequest request = getFakeInvocationRequest(id);
        request.setXrayTraceId(traceId);
        return request;
    }

    private static final LambdaRuntimeClientMaxRetriesExceededException fakelambdaRuntimeClientMaxRetriesExceededException = new LambdaRuntimeClientMaxRetriesExceededException("Fake max retries happened");

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        SampleHandler.resetStaticFields();
    }

    /*
     * com.amazonaws.services.lambda.runtime.api.client.util.SampleHandler contains static fields. These fields are expected to be shared if initialization is behaving as expected.
     * After execution of the Runtime loops, we should see that the SampleHandler.globalCounter has been acted on by all the threads.
     * The concurrent hashmap in SampleHandler.hashMap should also have all the correct count of Threads that ran.
     * IMPORTANT: This test fails through only timeout.
     */
    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testConcurrentRunWithPlatformThreads() throws Throwable {
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(true);
        when(concurrencyConfig.getNumberOfPlatformThreads()).thenReturn(4);

        InvocationRequest successfullInvocationRequest = getFakeInvocationRequest(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE);

        when(runtimeClient.nextInvocationWithExponentialBackoff(lambdaLogger))
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        // Success Reports Must Equal number of tasks that ran successfully.
        verify(runtimeClient, times(7)).reportInvocationSuccess(eq(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE), any(), any());
        // Hashmap keys should equal the number of threads (runtime loops).
        assertEquals(4, SampleHandler.hashMap.size());
        // Hashmap total count should equal all tasks that ran * number of iterations per task
        assertEquals(7 * SampleHandler.nOfIterations, SampleHandler.globalCounter.get());
    }
 
    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testConcurrentRunWithPlatformThreadsWithFailures() throws Throwable {
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.JSON);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(true);
        when(concurrencyConfig.getNumberOfPlatformThreads()).thenReturn(4);

        InvocationRequest successfullInvocationRequest = getFakeInvocationRequest(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE);
        InvocationRequest failImmediatelyRequest = getFakeInvocationRequest(SampleHandler.FAIL_IMMEDIATELY_OP_MODE);
        InvocationRequest userFaultRequest = mock(InvocationRequest.class);
        final String UserFaultID = "Injected Fault Request ID";
        when(userFaultRequest.getId()).thenThrow(UserFault.makeUserFault(new Exception("OH NO"), true)).thenReturn(UserFaultID);

        when(runtimeClient.nextInvocationWithExponentialBackoff(lambdaLogger))
        .thenReturn(failImmediatelyRequest)
        .thenReturn(userFaultRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        // One for each of failImmediatelyRequest and userFaultRequest in finally block 
        // Four for crashing the Four runtime loops in the outermost catch of the runtime loop after the Null responses.
        // 2 + 4 = 6
        verify(lambdaLogger, times(6)).log(anyString(), eq(LogLevel.ERROR));

        // Failed invokes should be reported.
        verify(runtimeClient).reportInvocationError(eq(SampleHandler.FAIL_IMMEDIATELY_OP_MODE), any(), any());
        verify(runtimeClient).reportInvocationError(eq(UserFaultID), any(), any());
        
        // Success Reports Must Equal number of tasks that ran successfully.
        verify(runtimeClient, times(2)).reportInvocationSuccess(eq(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE), any(), any());
        
        // Hashmap keys should equal the minumum between(number of threads (runtime loops) AND number of tasks that ran successfully).
        assertEquals(2, SampleHandler.hashMap.size());
        
        // Hashmap total count should equal all tasks that ran * number of iterations per task
        assertEquals(2 * SampleHandler.nOfIterations, SampleHandler.globalCounter.get());
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testConcurrentModeLoopDoesNotExitExceptForLambdaRuntimeClientMaxRetriesExceededException() throws Throwable {
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.JSON);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(true);
        when(concurrencyConfig.getNumberOfPlatformThreads()).thenReturn(1);

        InvocationRequest successfullInvocationRequest = getFakeInvocationRequest(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE);
        InvocationRequest failImmediatelyRequest = getFakeInvocationRequest(SampleHandler.FAIL_IMMEDIATELY_OP_MODE);

        InvocationRequest userFaultRequest = mock(InvocationRequest.class); // unrecoverable in sequential but recoverable in multiconcurrent mode.
        final String UserFaultID = "Injected Fault Request ID";
        when(userFaultRequest.getId()).thenThrow(UserFault.makeUserFault(new Exception("OH NO"), true)).thenReturn(UserFaultID);
        
        InvocationRequest virtualMachineErrorRequest = mock(InvocationRequest.class); // unrecoverable in sequential but recoverable in multiconcurrent mode.
        final String IOErrorID = "ioerr1";
        when(virtualMachineErrorRequest.getId()).thenThrow(UserFault.makeUserFault(new IOError(new Throwable()), true)).thenReturn(IOErrorID);

        when(runtimeClient.nextInvocationWithExponentialBackoff(lambdaLogger))
        .thenReturn(failImmediatelyRequest)
        .thenReturn(userFaultRequest)
        .thenReturn(virtualMachineErrorRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException)
        .thenReturn(successfullInvocationRequest);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);
         
         // One for each of failImmediatelyRequest, userFaultRequest, and virtualMachineErrorRequest + One for the runtime loop thread crashing.
         verify(lambdaLogger, times(4)).log(anyString(), eq(LogLevel.ERROR));
         
         // Failed invokes should be reported.
         verify(runtimeClient).reportInvocationError(eq(SampleHandler.FAIL_IMMEDIATELY_OP_MODE), any(), any());
         verify(runtimeClient).reportInvocationError(eq(UserFaultID), any(), any());
         verify(runtimeClient).reportInvocationError(eq(IOErrorID), any(), any());
         
         // Success Reports Must Equal number of tasks that ran successfully.
         verify(runtimeClient, times(2)).reportInvocationSuccess(eq(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE), any(), any());
         
         // Hashmap keys should equal the minumum between(number of threads (runtime loops) AND number of tasks that ran successfully).
         assertEquals(1, SampleHandler.hashMap.size());
         
         // Hashmap total count should equal all tasks that ran * number of iterations per task
         assertEquals(2 * SampleHandler.nOfIterations, SampleHandler.globalCounter.get());
    }
  
    /*
     * 
     * SdkInternalThreadLocal XRAY TRACE ID TESTS
     * 
     */

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testSdkInternalThreadLocalTraceIdIsInheritable() throws Throwable {
        ExecutorService parentExecutorPool = Executors.newFixedThreadPool(1000);
        CountDownLatch cdl = new CountDownLatch(1000);
        CountDownLatch childCdl = new CountDownLatch(1000);
        AtomicReference<Throwable> error = new AtomicReference<>();
        
        for (int i = 0; i < 1000; i++) {
            final int threadIndex = i;
            parentExecutorPool.submit(() -> {
                try {
                    String traceValue = "Val from parent thread" + threadIndex;
                    SdkInternalThreadLocal.put(CONCURRENT_TRACE_ID_KEY, traceValue);
                    
                    cdl.countDown();
                    cdl.await();

                    assertEquals(SdkInternalThreadLocal.get(CONCURRENT_TRACE_ID_KEY), traceValue);

                    ExecutorService internalExecutorPool = Executors.newFixedThreadPool(2);
                    internalExecutorPool.submit(() -> {
                        try {
                            assertEquals(SdkInternalThreadLocal.get(CONCURRENT_TRACE_ID_KEY), traceValue);
                        } catch (Throwable t) {
                            error.set(t);
                        } finally {
                            childCdl.countDown();
                        }
                    });
                } catch (Throwable t) {
                    error.set(t);
                    childCdl.countDown();
                }
            });
        }

        childCdl.await();
        if (error.get() != null) {
            throw error.get();
        }
        assertEquals(SdkInternalThreadLocal.get(CONCURRENT_TRACE_ID_KEY), null);
    }
    
    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testSdkInternalThreadLocalTraceIdIsCleared() throws Throwable {
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(true);
        when(concurrencyConfig.getNumberOfPlatformThreads()).thenReturn(1);

        InvocationRequest requestWithTrace = getFakeInvocationRequest("req_with_traceID", "test-trace-123");
        InvocationRequest requestWithNoTrace = getFakeInvocationRequest("req_without_traceID");
        
        when(runtimeClient.nextInvocationWithExponentialBackoff(any()))
            .thenReturn(requestWithTrace)
            .thenReturn(requestWithNoTrace)
            .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException);

        AtomicReference<Throwable> error = new AtomicReference<>();
        LambdaRequestHandler traceCheckingHandler = new LambdaRequestHandler() {
            @Override
            public ByteArrayOutputStream call(InvocationRequest request) throws Error, Exception {
                try {
                    if (request.getId().equals("req_without_traceID")) {
                        assertEquals(null, SdkInternalThreadLocal.get(CONCURRENT_TRACE_ID_KEY));
                    }
                    else {
                        assertEquals("test-trace-123", SdkInternalThreadLocal.get(CONCURRENT_TRACE_ID_KEY));
                    }
                } catch (Throwable t) {
                    error.set(t);
                }

                return new ByteArrayOutputStream();
            }
        };

        AWSLambda.startRuntimeLoops(traceCheckingHandler, lambdaLogger, concurrencyConfig, runtimeClient);
        
        if (error.get() != null) {
            throw error.get();
        }
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testSdkInternalThreadLocalTraceIdInConcurrentMode() throws Throwable {
        SdkInternalThreadLocalTraceIdHandler.resetStaticFields();

        // Create invocation requests with different trace IDs
        int numOfThreads = 1000;
        HashSet<String> traceIds = new HashSet<>();
        ArrayList<InvocationRequest> requests = new ArrayList<>();
        for (int i = 0; i < numOfThreads - 1; i++) {
            String randTId = java.util.UUID.randomUUID().toString();
            traceIds.add(randTId);
            requests.add(getFakeInvocationRequest(SdkInternalThreadLocalTraceIdHandler.CAPTURE_TRACE_ID_OP_MODE, randTId));
        }

        // Test Nulls as well.
        requests.add(getFakeInvocationRequest(SdkInternalThreadLocalTraceIdHandler.CAPTURE_TRACE_ID_OP_MODE, null));
        
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(true);
        when(concurrencyConfig.getNumberOfPlatformThreads()).thenReturn(numOfThreads);
        AtomicInteger iAtomic = new AtomicInteger();
        when(runtimeClient.nextInvocationWithExponentialBackoff(lambdaLogger))
                .thenAnswer((o) -> {
                    if (iAtomic.get() < numOfThreads) {
                        return requests.get(iAtomic.getAndIncrement());
                    } else {
                        throw fakelambdaRuntimeClientMaxRetriesExceededException;
                    }
                });

        Thread thread = new Thread(() -> { try {
            AWSLambda.startRuntimeLoops(SdkInternalThreadLocalRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);
        } catch (Exception e) {
        } });

        SdkInternalThreadLocalTraceIdHandler.readyLatch = new CountDownLatch(numOfThreads);
        thread.start();
        SdkInternalThreadLocalTraceIdHandler.readyLatch.await();
        SdkInternalThreadLocalTraceIdHandler.cdl.countDown();
        thread.join();
        
        for (String traceId : SdkInternalThreadLocalTraceIdHandler.capturedTraceIds.values()) {
            traceIds.remove(traceId);
        }

        assertTrue(traceIds.isEmpty());
    }
    
    /*
     * 
     * NON-CONCURRENT-MODE TESTS
     * 
     */

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testSequentialWithFatalUserFaultErrorStopsLoop() throws Throwable {
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.JSON);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(false);

        InvocationRequest successfullInvocationRequest = getFakeInvocationRequest(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE);
        InvocationRequest failImmediatelyRequest = getFakeInvocationRequest(SampleHandler.FAIL_IMMEDIATELY_OP_MODE); // recoverable error in all modes.
        
        InvocationRequest userFaultRequest = mock(InvocationRequest.class); // unrecoverable in sequential but recoverable in multiconcurrent mode.
        final String UserFaultID = "Injected Fault Request ID";
        when(userFaultRequest.getId()).thenThrow(UserFault.makeUserFault(new Exception("OH NO"), true)).thenReturn(UserFaultID);
        
        InvocationRequest virtualMachineErrorRequest = mock(InvocationRequest.class); // unrecoverable in sequential but recoverable in multiconcurrent mode.
        final String IOErrorID = "ioerr1";
        when(virtualMachineErrorRequest.getId()).thenThrow(UserFault.makeUserFault(new IOError(new Throwable()), true)).thenReturn(IOErrorID);

        when(runtimeClient.nextInvocation())
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(failImmediatelyRequest)
        .thenReturn(userFaultRequest)
        // these two should not be even feltched since userFaultRequest is not recoverable.
        .thenReturn(successfullInvocationRequest)
        .thenReturn(virtualMachineErrorRequest);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        // One for failImmediatelyRequest and userFaultRequest in finally block.
        verify(lambdaLogger, times(2)).log(anyString(), eq(LogLevel.ERROR));
        
        // Failed invokes should be reported.
        verify(runtimeClient).reportInvocationError(eq(SampleHandler.FAIL_IMMEDIATELY_OP_MODE), any(), any());
        verify(runtimeClient).reportInvocationError(eq(UserFaultID), any(), any());
        
        // Success Reports Must Equal number of tasks that ran successfully. And only 2 Error reports for failImmediatelyRequest and userFaultRequest.
        verify(runtimeClient, times(2)).reportInvocationSuccess(eq(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE), any(), any());
        verify(runtimeClient, times(2)).reportInvocationError(any(), any(), any());
        
        // Hashmap keys should equal one as it is not multithreaded.
        assertEquals(1, SampleHandler.hashMap.size());
        
        // Hashmap total count should equal all tasks that ran * number of iterations per task
        assertEquals(2 * SampleHandler.nOfIterations, SampleHandler.globalCounter.get());
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testSequentialWithVirtualMachineErrorStopsLoop() throws Throwable {
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.JSON);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(false);

        InvocationRequest successfullInvocationRequest = getFakeInvocationRequest(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE);
        InvocationRequest failImmediatelyRequest = getFakeInvocationRequest(SampleHandler.FAIL_IMMEDIATELY_OP_MODE); // recoverable error in all modes.
        
        InvocationRequest userFaultRequest = mock(InvocationRequest.class); // unrecoverable in sequential but recoverable in multiconcurrent mode.
        final String UserFaultID = "Injected Fault Request ID";
        when(userFaultRequest.getId()).thenThrow(UserFault.makeUserFault(new Exception("OH NO"), true)).thenReturn(UserFaultID);
        
        InvocationRequest virtualMachineErrorRequest = mock(InvocationRequest.class); // unrecoverable in sequential but recoverable in multiconcurrent mode.
        final String IOErrorID = "ioerr1";
        when(virtualMachineErrorRequest.getId()).thenThrow(UserFault.makeUserFault(new IOError(new Throwable()), true)).thenReturn(IOErrorID);

        when(runtimeClient.nextInvocation())
        .thenReturn(successfullInvocationRequest)
        .thenReturn(successfullInvocationRequest)
        .thenReturn(failImmediatelyRequest)
        .thenReturn(virtualMachineErrorRequest)
        // these two should not be even feltched since userFaultRequest is not recoverable.
        .thenReturn(successfullInvocationRequest)
        .thenReturn(userFaultRequest);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        // One for failImmediatelyRequest and userFaultRequest in finally block.
        verify(lambdaLogger, times(2)).log(anyString(), eq(LogLevel.ERROR));
        
        // Failed invokes should be reported.
        verify(runtimeClient).reportInvocationError(eq(SampleHandler.FAIL_IMMEDIATELY_OP_MODE), any(), any());
        verify(runtimeClient).reportInvocationError(eq(IOErrorID), any(), any());
        
        // Success Reports Must Equal number of tasks that ran successfully. And only 2 Error reports for failImmediatelyRequest and virtualMachineErrorRequest.
        verify(runtimeClient, times(2)).reportInvocationSuccess(eq(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE), any(), any());
        verify(runtimeClient, times(2)).reportInvocationError(any(), any(), any());
        
        // Hashmap keys should equal one as it is not multithreaded.
        assertEquals(1, SampleHandler.hashMap.size());
        
        // Hashmap total count should equal all tasks that ran * number of iterations per task
        assertEquals(2 * SampleHandler.nOfIterations, SampleHandler.globalCounter.get());
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testWorkerPoolInitializedEventEmittedOnceInMultiConcurrentMode() throws Throwable {
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.JSON);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(true);
        when(concurrencyConfig.getNumberOfPlatformThreads()).thenReturn(4);

        when(runtimeClient.nextInvocationWithExponentialBackoff(lambdaLogger))
                .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        org.mockito.ArgumentCaptor<byte[]> lineCaptor = org.mockito.ArgumentCaptor.forClass(byte[].class);
        verify(lambdaLogger, times(1)).log(lineCaptor.capture(), eq(LogLevel.DEBUG));

        com.amazonaws.lambda.thirdparty.org.json.JSONObject parsed =
                new com.amazonaws.lambda.thirdparty.org.json.JSONObject(
                        new String(lineCaptor.getValue(), java.nio.charset.StandardCharsets.UTF_8));
        com.amazonaws.lambda.thirdparty.org.json.JSONObject message = parsed.getJSONObject("message");
        assertEquals("runtime_worker_pool_initializing", message.getString("event"));
        assertEquals(4, message.getInt("workerCount"));
        assertEquals(4, message.getInt("executionEnvironmentMaxConcurrency"));
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testWorkerPoolInitializedEventNotEmittedInNonJsonLogFormat() throws Throwable {
        // Guard: no emission when the log format is not JSON, even in multi-concurrent mode
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.TEXT);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(true);
        when(concurrencyConfig.getNumberOfPlatformThreads()).thenReturn(2);

        when(runtimeClient.nextInvocationWithExponentialBackoff(lambdaLogger))
                .thenThrow(fakelambdaRuntimeClientMaxRetriesExceededException);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        verify(lambdaLogger, never()).log(any(byte[].class), any(LogLevel.class));
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testWorkerPoolInitializedEventNotEmittedInSequentialMode() throws Throwable {
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(false);

        InvocationRequest fatalRequest = mock(InvocationRequest.class);
        when(fatalRequest.getId()).thenThrow(UserFault.makeUserFault(new IOError(new Throwable()), true)).thenReturn("fatal");
        when(runtimeClient.nextInvocation()).thenReturn(fatalRequest);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        verify(lambdaLogger, never()).log(any(byte[].class), any(LogLevel.class));
    }

    /*
     * Pins the exact wire format of the hand-built log line: "message" must be a nested
     * JSON object with exactly the documented schema, inside a valid envelope.
     */
    @Test
    void testWorkerPoolInitializedEventJsonWireFormat() {
        String line = new AWSLambda.WorkerPoolInitializedEvent(16, 16).toJsonLogLine();
        org.junit.jupiter.api.Assertions.assertTrue(line.endsWith("\n"));

        com.amazonaws.lambda.thirdparty.org.json.JSONObject parsed =
                new com.amazonaws.lambda.thirdparty.org.json.JSONObject(line);
        assertEquals("DEBUG", parsed.getString("level"));
        org.junit.jupiter.api.Assertions.assertNotNull(parsed.getString("timestamp"));
        assertEquals(3, parsed.length());

        com.amazonaws.lambda.thirdparty.org.json.JSONObject message = parsed.getJSONObject("message");
        assertEquals("runtime_worker_pool_initializing", message.getString("event"));
        assertEquals(16, message.getInt("workerCount"));
        assertEquals(16, message.getInt("executionEnvironmentMaxConcurrency"));
        assertEquals(3, message.length());
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testInvocationIdIsPassedToReportSuccess() throws Throwable {
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(false);

        InvocationRequest requestWithInvId = getFakeInvocationRequest(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE);
        requestWithInvId.setInvocationId("test-inv-uuid-1234");

        // Fatal error to stop the loop after one successful invocation
        InvocationRequest fatalRequest = mock(InvocationRequest.class);
        when(fatalRequest.getId()).thenThrow(UserFault.makeUserFault(new IOError(new Throwable()), true)).thenReturn("fatal");

        when(runtimeClient.nextInvocation())
                .thenReturn(requestWithInvId)
                .thenReturn(fatalRequest);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        verify(runtimeClient).reportInvocationSuccess(
                eq(SampleHandler.ADD_ENTRY_TO_MAP_ID_OP_MODE), any(), eq("test-inv-uuid-1234"));
    }

    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testInvocationIdIsPassedToReportError() throws Throwable {
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.JSON);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(false);

        InvocationRequest requestWithInvId = getFakeInvocationRequest(SampleHandler.FAIL_IMMEDIATELY_OP_MODE);
        requestWithInvId.setInvocationId("test-inv-uuid-5678");

        // Fatal error to stop the loop after one error invocation
        InvocationRequest fatalRequest = mock(InvocationRequest.class);
        when(fatalRequest.getId()).thenThrow(UserFault.makeUserFault(new IOError(new Throwable()), true)).thenReturn("fatal");

        when(runtimeClient.nextInvocation())
                .thenReturn(requestWithInvId)
                .thenReturn(fatalRequest);

        AWSLambda.startRuntimeLoops(lambdaRequestHandler, lambdaLogger, concurrencyConfig, runtimeClient);

        verify(runtimeClient).reportInvocationError(
                eq(SampleHandler.FAIL_IMMEDIATELY_OP_MODE), any(), eq("test-inv-uuid-5678"));
    }

    /*
     * A handler that fails after interrupting its own thread must not leave the flag set for
     * the next invocation on the same loop thread. The flag must be cleared on the error path,
     * not only the success path.
     */
    @Test
    @Timeout(value = 1, unit = TimeUnit.MINUTES)
    void testInterruptFlagIsClearedAfterFailedInvocation() throws Throwable {
        when(lambdaLogger.getLogFormat()).thenReturn(LogFormat.JSON);
        when(concurrencyConfig.isMultiConcurrent()).thenReturn(false);

        final String FAIL_INTERRUPTED = "FAIL_AFTER_INTERRUPT";
        final String CAPTURE_FLAG = "CAPTURE_INTERRUPT_FLAG";
        AtomicBoolean interruptedOnNextInvocation = new AtomicBoolean(false);

        LambdaRequestHandler handler = new LambdaRequestHandler() {
            @Override
            public ByteArrayOutputStream call(InvocationRequest request) throws Error, Exception {
                if (FAIL_INTERRUPTED.equals(request.getId())) {
                    // handler interrupts its own thread then throws
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("boom");
                }
                if (CAPTURE_FLAG.equals(request.getId())) {
                    interruptedOnNextInvocation.set(Thread.currentThread().isInterrupted());
                }
                return new ByteArrayOutputStream();
            }
        };

        InvocationRequest failRequest = getFakeInvocationRequest(FAIL_INTERRUPTED);
        InvocationRequest captureRequest = getFakeInvocationRequest(CAPTURE_FLAG);
        // Fatal error to stop the loop after the two invocations above.
        InvocationRequest fatalRequest = mock(InvocationRequest.class);
        when(fatalRequest.getId()).thenThrow(UserFault.makeUserFault(new IOError(new Throwable()), true)).thenReturn("fatal");

        when(runtimeClient.nextInvocation())
                .thenReturn(failRequest)
                .thenReturn(captureRequest)
                .thenReturn(fatalRequest);

        AWSLambda.startRuntimeLoops(handler, lambdaLogger, concurrencyConfig, runtimeClient);

        // The failed invocation reported an error, and the next invocation started with a clean flag.
        verify(runtimeClient).reportInvocationError(eq(FAIL_INTERRUPTED), any(), any());
        org.junit.jupiter.api.Assertions.assertFalse(
                interruptedOnNextInvocation.get(),
                "interrupt flag set by a failed invocation must not leak into the next invocation");
    }
}