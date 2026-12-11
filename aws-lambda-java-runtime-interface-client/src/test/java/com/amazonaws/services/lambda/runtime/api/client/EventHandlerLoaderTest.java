package com.amazonaws.services.lambda.runtime.api.client;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.CustomPojoSerializer;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.api.client.runtimeapi.dto.InvocationRequest;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventHandlerLoaderTest {

    @Test
    void RequestHandlerTest() throws Exception {
        String handler = "test.lambda.handlers.RequestHandlerImpl";
        LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
        assertSuccessfulInvocation(lambdaRequestHandler);
    }

    @Test
    void RequestStreamHandlerTest() throws Exception {
        String handler = "test.lambda.handlers.RequestStreamHandlerImpl";
        LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
        assertSuccessfulInvocation(lambdaRequestHandler);
    }

    @Test
    void PojoHandlerTest_noParams() throws Exception {
        String handler = "test.lambda.handlers.POJOHanlderImpl::noParamsHandler";
        LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
        assertSuccessfulInvocation(lambdaRequestHandler);
    }

    @Test
    void PojoHandlerTest_oneParamEvent() throws Exception {
        String handler = "test.lambda.handlers.POJOHanlderImpl::oneParamHandler_event";
        LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
        assertSuccessfulInvocation(lambdaRequestHandler);
    }

    @Test
    void PojoHandlerTest_oneParamContext() throws Exception {
        String handler = "test.lambda.handlers.POJOHanlderImpl::oneParamHandler_context";
        LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
        assertSuccessfulInvocation(lambdaRequestHandler);
    }

    @Test
    void PojoHandlerTest_twoParams() throws Exception {
        String handler = "test.lambda.handlers.POJOHanlderImpl::twoParamsHandler";
        LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
        assertSuccessfulInvocation(lambdaRequestHandler);
    }

    @Test
    void GenericInheritedRequestHandlerMethodSyntax_usesExactTypesWithCustomSerializer() throws Exception {
        RecordingCustomSerializer recorder = new RecordingCustomSerializer(
                new ExampleRequest("hello"),
                "{\"result\":\"echo:hello\"}"
        );
        withCustomSerializer(recorder, () -> {
            String handler = ExampleLambdaFunction.class.getName() + "::handleRequest";
            LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
            InvocationRequest invocationRequest = getJsonInvocationRequest("{\"value\":\"hello\"}");

            ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
            assertEquals("{\"result\":\"echo:hello\"}", result.toString());
            assertEquals(ExampleRequest.class, recorder.fromJsonStreamType.get());
            assertEquals(ExampleResponse.class, recorder.toJsonType.get());
        });
    }

    @Test
    void GenericInheritedRequestHandlerMethodSyntax_deserializesAndSerializesWithJackson() throws Exception {
        clearTypeCache();
        String handler = ExampleLambdaFunction.class.getName() + "::handleRequest";
        LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
        InvocationRequest invocationRequest = getJsonInvocationRequest("{\"value\":\"hello\"}");

        ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
        assertEquals("{\"result\":\"echo:hello\"}", result.toString());
    }

    @Test
    void GenericInheritedPojoBaseWithoutRequestHandler_usesExactTypes() throws Exception {
        RecordingCustomSerializer recorder = new RecordingCustomSerializer(
                new ExampleRequest("pojo"),
                "{\"result\":\"pojo:pojo\"}"
        );
        withCustomSerializer(recorder, () -> {
            String handler = ConcretePojoHandler.class.getName() + "::handle";
            LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
            InvocationRequest invocationRequest = getJsonInvocationRequest("{\"value\":\"pojo\"}");

            ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
            assertEquals("{\"result\":\"pojo:pojo\"}", result.toString());
            assertEquals(ExampleRequest.class, recorder.fromJsonStreamType.get());
            assertEquals(ExampleResponse.class, recorder.toJsonType.get());
        });
    }

    @Test
    void GenericInheritedInterfaceDefaultMethod_usesExactTypes() throws Exception {
        RecordingCustomSerializer recorder = new RecordingCustomSerializer(
                new ExampleRequest("iface"),
                "{\"result\":\"iface:iface\"}"
        );
        withCustomSerializer(recorder, () -> {
            String handler = ConcreteInterfaceHandler.class.getName() + "::handleDefault";
            LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
            InvocationRequest invocationRequest = getJsonInvocationRequest("{\"value\":\"iface\"}");

            ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
            assertEquals("{\"result\":\"iface:iface\"}", result.toString());
            assertEquals(ExampleRequest.class, recorder.fromJsonStreamType.get());
            assertEquals(ExampleResponse.class, recorder.toJsonType.get());
        });
    }

    @Test
    void GenericInheritedMultiLevelNestedParameterizedAndArrayTypes_usesExactTypes() throws Exception {
        Type expectedInputType = ConcreteMultiLevelFunction.class.getMethod("expectedInputSignature", List.class)
                .getGenericParameterTypes()[0];
        RecordingCustomSerializer recorder = new RecordingCustomSerializer(
                Collections.singletonList(new ExampleRequest("multi")),
                "[{\"result\":\"multi:multi\"}]"
        );
        withCustomSerializer(recorder, () -> {
            String handler = ConcreteMultiLevelFunction.class.getName() + "::handleRequest";
            LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
            InvocationRequest invocationRequest = getJsonInvocationRequest("[{\"value\":\"multi\"}]");

            ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
            assertEquals("[{\"result\":\"multi:multi\"}]", result.toString());
            Type actualInputType = recorder.fromJsonStreamType.get();
            assertTrue(actualInputType instanceof ParameterizedType);
            assertEquals(expectedInputType, actualInputType);
            assertEquals(ExampleResponse[].class, recorder.toJsonType.get());
        });
    }

    @Test
    void GenericInheritedBoundedRequestHandlerMethodSyntax_usesExactTypes() throws Exception {
        RecordingCustomSerializer recorder = new RecordingCustomSerializer(
                new ExampleRequest("bounded"),
                "{\"result\":\"bounded:bounded\"}"
        );
        withCustomSerializer(recorder, () -> {
            String handler = BoundedLambdaFunction.class.getName() + "::handleRequest";
            LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
            InvocationRequest invocationRequest = getJsonInvocationRequest("{\"value\":\"bounded\"}");

            ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
            assertEquals("{\"result\":\"bounded:bounded\"}", result.toString());
            assertEquals(ExampleRequest.class, recorder.fromJsonStreamType.get());
            assertEquals(ExampleResponse.class, recorder.toJsonType.get());
        });
    }

    @Test
    void GenericInheritedVoidReturnTypeMethodSyntax_skipsOutputSerialization() throws Exception {
        RecordingCustomSerializer recorder = new RecordingCustomSerializer(
                new ExampleRequest("void"),
                "ignored"
        );
        withCustomSerializer(recorder, () -> {
            String handler = VoidLambdaFunction.class.getName() + "::handleRequest";
            LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
            InvocationRequest invocationRequest = getJsonInvocationRequest("{\"value\":\"void\"}");

            ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
            assertEquals("null", result.toString());
            assertEquals(ExampleRequest.class, recorder.fromJsonStreamType.get());
            assertNull(recorder.toJsonType.get());
        });
    }

    @Test
    void GenericInheritedMethodWithShadowedTypeVariableName_preservesMethodTypeVarAndResolvesClassTypeVar() throws Exception {
        RecordingCustomSerializer recorder = new RecordingCustomSerializer(
                "raw-input",
                "{\"result\":\"shadowed\"}"
        );
        withCustomSerializer(recorder, () -> {
            String handler = ShadowedMethodHandler.class.getName() + "::handleShadowed";
            LambdaRequestHandler lambdaRequestHandler = getLambdaRequestHandler(handler);
            InvocationRequest invocationRequest = getJsonInvocationRequest("\"raw-input\"");

            ByteArrayOutputStream result = lambdaRequestHandler.call(invocationRequest);
            assertEquals("{\"result\":\"shadowed\"}", result.toString());
            Type actualInputType = recorder.fromJsonStreamType.get();
            assertNotNull(actualInputType);
            assertTrue(actualInputType instanceof TypeVariable);
            assertEquals(ShadowedBase.class.getDeclaredMethod("handleShadowed", Object.class, Context.class),
                    ((TypeVariable<?>) actualInputType).getGenericDeclaration());
            assertEquals(ExampleResponse.class, recorder.toJsonType.get());
        });
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private static void withCustomSerializer(CustomPojoSerializer serializer, ThrowingRunnable action) throws Exception {
        Field serializerField = PojoSerializerLoader.class.getDeclaredField("customPojoSerializer");
        serializerField.setAccessible(true);
        Field initializedField = PojoSerializerLoader.class.getDeclaredField("initialized");
        initializedField.setAccessible(true);
        try {
            clearTypeCache();
            serializerField.set(null, serializer);
            initializedField.set(null, true);
            action.run();
        } finally {
            clearTypeCache();
            serializerField.set(null, null);
            initializedField.set(null, false);
        }
    }

    private static void clearTypeCache() throws Exception {
        Field typeCacheField = EventHandlerLoader.class.getDeclaredField("typeCache");
        typeCacheField.setAccessible(true);
        ((ThreadLocal<?>) typeCacheField.get(null)).remove();
    }

    private static InvocationRequest getJsonInvocationRequest(String json) {
        InvocationRequest invocationRequest = new InvocationRequest();
        invocationRequest.setContent(json.getBytes(StandardCharsets.UTF_8));
        invocationRequest.setId("id");
        invocationRequest.setXrayTraceId("traceId");
        return invocationRequest;
    }

    private static final class RecordingCustomSerializer implements CustomPojoSerializer {
        final AtomicReference<Type> fromJsonStreamType = new AtomicReference<>();
        final AtomicReference<Type> toJsonType = new AtomicReference<>();
        private final Object deserializedValue;
        private final String serializedOutput;

        RecordingCustomSerializer(Object deserializedValue, String serializedOutput) {
            this.deserializedValue = deserializedValue;
            this.serializedOutput = serializedOutput;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T fromJson(InputStream input, Type type) {
            fromJsonStreamType.set(type);
            return (T) deserializedValue;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T fromJson(String input, Type type) {
            fromJsonStreamType.set(type);
            return (T) deserializedValue;
        }

        @Override
        public <T> void toJson(T value, OutputStream output, Type type) {
            toJsonType.set(type);
            try {
                output.write(serializedOutput.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    public static class BaseRequest {
        private String value;

        public BaseRequest() {
        }

        public BaseRequest(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        public void setValue(String value) {
            this.value = value;
        }
    }

    public static class ExampleRequest extends BaseRequest {
        public ExampleRequest() {
        }

        public ExampleRequest(String value) {
            super(value);
        }
    }

    public static class BaseResponse {
        private String result;

        public BaseResponse() {
        }

        public BaseResponse(String result) {
            this.result = result;
        }

        public String getResult() {
            return result;
        }

        public void setResult(String result) {
            this.result = result;
        }
    }

    public static class ExampleResponse extends BaseResponse {
        public ExampleResponse() {
        }

        public ExampleResponse(String result) {
            super(result);
        }
    }

    public abstract static class LambdaFunctionBase<InputT, OutputT> implements RequestHandler<InputT, OutputT> {
        @Override
        public OutputT handleRequest(InputT input, Context context) {
            return doHandleRequest(input, context);
        }

        protected abstract OutputT doHandleRequest(InputT input, Context context);
    }

    public static class ExampleLambdaFunction extends LambdaFunctionBase<ExampleRequest, ExampleResponse> {
        @Override
        protected ExampleResponse doHandleRequest(ExampleRequest input, Context context) {
            return new ExampleResponse("echo:" + input.getValue());
        }
    }

    public abstract static class GenericPojoBase<I, O> {
        public O handle(I input) {
            return process(input);
        }

        protected abstract O process(I input);
    }

    public static class ConcretePojoHandler extends GenericPojoBase<ExampleRequest, ExampleResponse> {
        @Override
        protected ExampleResponse process(ExampleRequest input) {
            return new ExampleResponse("pojo:" + input.getValue());
        }
    }

    public interface GenericHandlerInterface<I, O> {
        default O handleDefault(I input, Context context) {
            return process(input);
        }

        O process(I input);
    }

    public static class ConcreteInterfaceHandler implements GenericHandlerInterface<ExampleRequest, ExampleResponse> {
        @Override
        public ExampleResponse process(ExampleRequest input) {
            return new ExampleResponse("iface:" + input.getValue());
        }
    }

    public abstract static class MidLevelGenericBase<ReqT, RespT> extends LambdaFunctionBase<List<ReqT>, RespT[]> {
    }

    public static class ConcreteMultiLevelFunction extends MidLevelGenericBase<ExampleRequest, ExampleResponse> {
        @SuppressWarnings("unused")
        public void expectedInputSignature(List<ExampleRequest> items) {
        }

        @Override
        protected ExampleResponse[] doHandleRequest(List<ExampleRequest> input, Context context) {
            return new ExampleResponse[]{new ExampleResponse("multi:" + input.get(0).getValue())};
        }
    }

    public abstract static class BoundedLambdaBase<InputT extends BaseRequest, OutputT extends BaseResponse>
            implements RequestHandler<InputT, OutputT> {
        @Override
        public OutputT handleRequest(InputT input, Context context) {
            return process(input);
        }

        protected abstract OutputT process(InputT input);
    }

    public static class BoundedLambdaFunction extends BoundedLambdaBase<ExampleRequest, ExampleResponse> {
        @Override
        protected ExampleResponse process(ExampleRequest input) {
            return new ExampleResponse("bounded:" + input.getValue());
        }
    }

    public static class VoidLambdaFunction extends LambdaFunctionBase<ExampleRequest, Void> {
        @Override
        protected Void doHandleRequest(ExampleRequest input, Context context) {
            Objects.requireNonNull(input);
            return null;
        }
    }

    public abstract static class ShadowedBase<InputT, OutputT> {
        @SuppressWarnings("hiding")
        public <InputT> OutputT handleShadowed(InputT input, Context context) {
            return convert(input);
        }

        protected abstract OutputT convert(Object input);
    }

    public static class ShadowedMethodHandler extends ShadowedBase<ExampleRequest, ExampleResponse> {
        @Override
        protected ExampleResponse convert(Object input) {
            return new ExampleResponse("shadowed");
        }
    }

    private LambdaRequestHandler getLambdaRequestHandler(String handler) throws ClassNotFoundException {
        ClassLoader cl = this.getClass().getClassLoader();
        HandlerInfo handlerInfo = HandlerInfo.fromString(handler, cl);
        return EventHandlerLoader.loadEventHandler(handlerInfo);
    }

    private static void assertSuccessfulInvocation(LambdaRequestHandler lambdaRequestHandler) throws Exception {
        InvocationRequest invocationRequest = getTestInvocationRequest();

        ByteArrayOutputStream resultBytes = lambdaRequestHandler.call(invocationRequest);
        String result = resultBytes.toString();

        assertEquals("\"success\"", result);
    }

    private static InvocationRequest getTestInvocationRequest() {
        InvocationRequest invocationRequest = new InvocationRequest();
        invocationRequest.setContent("\"Hello\"".getBytes());
        invocationRequest.setId("id");
        invocationRequest.setXrayTraceId("traceId");
        return invocationRequest;
    }

    // Multithreaded test methods

    @Test
    void RequestHandlerTest_Multithreaded() throws Exception {
        testHandlerConcurrency("test.lambda.handlers.RequestHandlerImpl");
    }

    @Test
    void RequestStreamHandlerTest_Multithreaded() throws Exception {
        testHandlerConcurrency("test.lambda.handlers.RequestStreamHandlerImpl");
    }

    @Test
    void PojoHandlerTest_noParams_Multithreaded() throws Exception {
        testHandlerConcurrency("test.lambda.handlers.POJOHanlderImpl::noParamsHandler");
    }

    @Test
    void PojoHandlerTest_oneParamEvent_Multithreaded() throws Exception {
        testHandlerConcurrency("test.lambda.handlers.POJOHanlderImpl::oneParamHandler_event");
    }

    @Test
    void PojoHandlerTest_oneParamContext_Multithreaded() throws Exception {
        testHandlerConcurrency("test.lambda.handlers.POJOHanlderImpl::oneParamHandler_context");
    }

    @Test
    void PojoHandlerTest_twoParams_Multithreaded() throws Exception {
        testHandlerConcurrency("test.lambda.handlers.POJOHanlderImpl::twoParamsHandler");
    }

    private void testHandlerConcurrency(String handlerName) throws Exception {
        // Create one handler instance
        LambdaRequestHandler handler = getLambdaRequestHandler(handlerName);
        
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        List<Future<String>> futures = new ArrayList<>();
        CountDownLatch startLatch = new CountDownLatch(1);
        
        try {
            for (int i = 0; i < threadCount; i++) {
                futures.add(executor.submit(() -> {
                    try {
                        InvocationRequest request = getTestInvocationRequest();
                        startLatch.await();
                        ByteArrayOutputStream result = handler.call(request);
                        return result.toString();
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }));
            }
            
            // Release all threads simultaneously and Verify all invocations return the expected result
            startLatch.countDown();
            
            for (Future<String> future : futures) {
                String result = future.get(5, TimeUnit.SECONDS);
                assertEquals("\"success\"", result);
            }
        } finally {
            executor.shutdown();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
        }
    }
}
