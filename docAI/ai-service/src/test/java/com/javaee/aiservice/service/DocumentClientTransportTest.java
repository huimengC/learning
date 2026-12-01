package com.javaee.aiservice.service;

import com.javaee.aiservice.client.DocumentServiceClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

/** Spring JdkClientHttpRequestFactory and OpenFeign no-retry transport contract. */
class DocumentClientTransportTest {
    @Test void repeatedAuthorizationErrorsDoNotOpenTheUpstreamCircuit() throws Exception {
        new com.javaee.aiservice.config.DocumentCircuitConfig().load();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var calls=new AtomicInteger();
        server.createContext("/api/documents/7",exchange->{calls.incrementAndGet();exchange.sendResponseHeaders(403,-1);exchange.close();});server.start();
        try{
            var target=new DocumentServiceClient();ReflectionTestUtils.setField(target,"documentServiceUrl","http://127.0.0.1:"+server.getAddress().getPort());
            var factory=new org.springframework.aop.aspectj.annotation.AspectJProxyFactory(target);factory.addAspect(new com.alibaba.csp.sentinel.annotation.aspectj.SentinelResourceAspect());
            DocumentServiceClient client=factory.getProxy();
            for(int i=0;i<5;i++)assertThatThrownBy(()->client.getDocument("7")).isInstanceOf(org.springframework.web.client.HttpClientErrorException.class);
            assertThat(calls.get()).isEqualTo(5);
        }finally{server.stop(0);com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager.loadRules(java.util.List.of());}
    }

    @Test void failedDocumentStorageCallsAreBlockedAfterTheFailureThreshold() throws Exception {
        new com.javaee.aiservice.config.DocumentCircuitConfig().load();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var calls=new AtomicInteger();
        server.createContext("/api/documents/7",exchange->{calls.incrementAndGet();exchange.sendResponseHeaders(500,-1);exchange.close();});server.start();
        try{
            var target=new DocumentServiceClient();ReflectionTestUtils.setField(target,"documentServiceUrl","http://127.0.0.1:"+server.getAddress().getPort());
            var factory=new org.springframework.aop.aspectj.annotation.AspectJProxyFactory(target);factory.addAspect(new com.alibaba.csp.sentinel.annotation.aspectj.SentinelResourceAspect());
            DocumentServiceClient client=factory.getProxy();
            for(int i=0;i<5;i++)assertThatThrownBy(()->client.getDocument("7")).isInstanceOf(Exception.class);
            assertThat(calls.get()).isLessThan(5);
        }finally{server.stop(0);com.alibaba.csp.sentinel.slots.block.degrade.DegradeRuleManager.loadRules(java.util.List.of());}
    }
    @Test void redirectDoesNotForwardUserRequestToAnotherEndpoint() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var forwarded=new AtomicInteger();
        server.createContext("/api/documents/7",exchange->{exchange.getResponseHeaders().add("Location","/target");exchange.sendResponseHeaders(302,-1);exchange.close();});
        server.createContext("/target",exchange->{forwarded.incrementAndGet();exchange.sendResponseHeaders(200,-1);exchange.close();});server.start();
        try{
            var client=new DocumentServiceClient();
            ReflectionTestUtils.setField(client,"documentServiceUrl","http://127.0.0.1:"+server.getAddress().getPort());
            assertThatThrownBy(()->client.getDocument("7")).isInstanceOf(RuntimeException.class);
            assertThat(forwarded.get()).isZero();
        }finally{server.stop(0);}
    }
}
