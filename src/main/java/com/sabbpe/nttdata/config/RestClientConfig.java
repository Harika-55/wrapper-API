package com.sabbpe.nttdata.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Slf4j
@Configuration
public class RestClientConfig {

    @Bean
    public RestTemplate restTemplate() {
        ClientHttpRequestFactory requestFactory =
                new BufferingClientHttpRequestFactory(new SimpleClientHttpRequestFactory());

        RestTemplate restTemplate = new RestTemplate(requestFactory);
        restTemplate.getInterceptors().add(new OutboundLoggingInterceptor());
        return restTemplate;
    }

    static class OutboundLoggingInterceptor implements ClientHttpRequestInterceptor {
        @Override
        public ClientHttpResponse intercept(
                org.springframework.http.HttpRequest request,
                byte[] body,
                ClientHttpRequestExecution execution
        ) throws IOException {
            String requestBody = new String(body, StandardCharsets.UTF_8);
            log.info("OUTBOUND HTTP REQUEST: method={} url={} headers={} body={}",
                    request.getMethod(), request.getURI(), request.getHeaders(), requestBody);

            ClientHttpResponse response = execution.execute(request, body);
            String responseBody = StreamUtils.copyToString(response.getBody(), StandardCharsets.UTF_8);
            log.info("OUTBOUND HTTP RESPONSE: status={} headers={} body={}",
                    response.getStatusCode(), response.getHeaders(), responseBody);
            return response;
        }
    }
}
