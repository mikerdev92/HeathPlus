package com.healthplus.common.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;

/** Registers shared servlet-stack beans in every MVC service that depends on libs:common. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Import({GlobalExceptionHandler.class, InternalEnvelopeAdvice.class})
public class CommonWebAutoConfiguration {
}
