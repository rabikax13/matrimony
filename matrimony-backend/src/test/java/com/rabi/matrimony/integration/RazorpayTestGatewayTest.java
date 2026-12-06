package com.rabi.matrimony.integration;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RazorpayTestGatewayTest {
    private static final int TOTAL = 35282;
    private final HttpClient http = mock(HttpClient.class);
    private final RazorpayTestGateway gateway = new RazorpayTestGateway(JsonMapper.builder().build(), http,
            "rzp_test_fixture", "test_fixture_secret");

    @Test
    void acceptsOnlyACapturedPaymentLinkedToThisOrderAndAmount() throws Exception {
        UUID id = UUID.randomUUID();
        var link = response("""
                {"id":"plink_fixture","reference_id":"%s","amount":35282,"amount_paid":35282,"currency":"INR",
                "status":"paid","order_id":"order_fixture","payments":[{"payment_id":"pay_fixture","amount":35282}]}
                """.formatted(id));
        var differentOrder = response("""
                {"id":"pay_fixture","order_id":"order_other","currency":"INR","amount":35282,"captured":true}
                """);
        var authorized = response("""
                {"id":"pay_fixture","order_id":"order_fixture","currency":"INR","amount":35282,"captured":false}
                """);
        var captured = response("""
                {"id":"pay_fixture","order_id":"order_fixture","currency":"INR","amount":35282,"captured":true}
                """);
        when(http.send(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(link, differentOrder, link, authorized, link, captured);

        assertNull(gateway.checkOrder("plink_fixture", id, TOTAL).paymentId());
        assertNull(gateway.checkOrder("plink_fixture", id, TOTAL).paymentId());
        assertEquals("pay_fixture", gateway.checkOrder("plink_fixture", id, TOTAL).paymentId());
    }

    @Test
    void sendsStableRefundKeyAndReadsProcessedRefund() throws Exception {
        var processed = response("""
                {"id":"rfnd_fixture","payment_id":"pay_fixture","currency":"INR","amount":35282,"status":"processed"}
                """);
        when(http.send(any(HttpRequest.class), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenReturn(processed);
        String key = UUID.randomUUID() + "-0";
        assertEquals("processed", gateway.requestRefund("pay_fixture", TOTAL, key).status());
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(), org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<String>>any());
        assertEquals(key, request.getValue().headers().firstValue("X-Refund-Idempotency").orElseThrow());
        assertEquals("/v1/payments/pay_fixture/refund", request.getValue().uri().getPath());
        assertFalse(new RazorpayTestGateway(JsonMapper.builder().build(), http,
                "rzp_live_fixture", "test_fixture_secret").available());
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<String> response(String body) {
        HttpResponse<String> result = mock(HttpResponse.class);
        when(result.statusCode()).thenReturn(200);
        when(result.body()).thenReturn(body);
        return result;
    }
}
