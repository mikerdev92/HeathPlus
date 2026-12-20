package com.healthplus.common.feign;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.codec.Decoder;
import feign.codec.ErrorDecoder;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(ErrorDecoder.class)
public class CommonFeignAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(ErrorDecoder.class)
    ErrorDecoder apiErrorDecoder(ObjectMapper mapper) {
        return new ApiErrorDecoder(mapper);
    }

    /** Unwraps the {@code ApiResponse} envelope of every service-to-service answer (API conventions §4). */
    @Bean
    @ConditionalOnMissingBean(Decoder.class)
    Decoder envelopeDecoder(ObjectMapper mapper) {
        return new EnvelopeDecoder(mapper);
    }
}
