package com.hmdp.config;

import com.hmdp.controller.VoucherController;
import com.hmdp.dto.Result;
import com.hmdp.dto.UserDTO;
import com.hmdp.entity.Voucher;
import com.hmdp.service.IVoucherService;
import com.hmdp.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.Collections;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Voucher authentication regression tests using the application's MVC interceptors.
 * References: RuoYi-Vue SecurityConfig#filterChain; yudao-cloud
 * GlobalExceptionContentTypeResolverTest#setUp and SseControllerTest login lifecycle.
 */
class VoucherAuthenticationTest {

    private AnnotationConfigWebApplicationContext context;
    private MockMvc mockMvc;
    private IVoucherService voucherService;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestConfiguration.class);
        context.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        voucherService = context.getBean(IVoucherService.class);
    }

    @AfterEach
    void tearDown() {
        UserHolder.removeUser();
        context.close();
    }

    @Test
    void anonymousCannotCreateVoucher() throws Exception {
        mockMvc.perform(post("/voucher").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(voucherService);
    }

    @Test
    void anonymousCannotCreateSeckillVoucher() throws Exception {
        mockMvc.perform(post("/voucher/seckill").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(voucherService);
    }

    @Test
    void anonymousCanReadShopVouchers() throws Exception {
        when(voucherService.queryVoucherOfShop(1L)).thenReturn(Result.ok(Collections.emptyList()));

        mockMvc.perform(get("/voucher/list/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(voucherService).queryVoucherOfShop(1L);
    }

    @Test
    void loggedInUserCanCreateVoucher() throws Exception {
        login();
        when(voucherService.save(any(Voucher.class))).thenReturn(true);

        mockMvc.perform(post("/voucher").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(voucherService).save(any(Voucher.class));
    }

    @Test
    void loggedInUserCanCreateSeckillVoucher() throws Exception {
        login();

        mockMvc.perform(post("/voucher/seckill").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(voucherService).addSeckillVoucher(any(Voucher.class));
    }

    private void login() {
        UserDTO user = new UserDTO();
        user.setId(1L);
        UserHolder.saveUser(user);
    }

    @Configuration
    @EnableWebMvc
    @Import({MvcConfig.class, VoucherController.class})
    static class TestConfiguration {

        @Bean
        StringRedisTemplate stringRedisTemplate() {
            return mock(StringRedisTemplate.class);
        }

        @Bean
        IVoucherService voucherService() {
            return mock(IVoucherService.class);
        }
    }
}
