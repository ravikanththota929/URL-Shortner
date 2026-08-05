package com.urlshortener.controller;

import com.urlshortener.exception.GlobalExceptionHandler;
import com.urlshortener.service.RedirectResult;
import com.urlshortener.service.RedirectService;
import com.urlshortener.service.UserAgentNormalizer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer slice test — mocks {@link RedirectService}, so no PostgreSQL or
 * Redis is required to run these tests.
 */
@WebMvcTest(controllers = RedirectController.class)
@Import(GlobalExceptionHandler.class)
class RedirectControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private RedirectService redirectService;

    @MockBean
    private UserAgentNormalizer userAgentNormalizer;

    @Test
    void activeUrl_returns302WithLocationHeader() throws Exception {
        when(redirectService.getRedirect(eq("abc1234"), any())).thenReturn(RedirectResult.found("https://example.com"));

        mockMvc.perform(get("/r/abc1234"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com"))
                .andExpect(content().string(""));
    }

    @Test
    void missingUrl_returns404() throws Exception {
        when(redirectService.getRedirect(eq("missing"), any())).thenReturn(RedirectResult.notFound());

        mockMvc.perform(get("/r/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("SHORT_URL_NOT_FOUND"));
    }

    @Test
    void inactiveUrl_returns404() throws Exception {
        when(redirectService.getRedirect(eq("inactive1"), any())).thenReturn(RedirectResult.notFound());

        mockMvc.perform(get("/r/inactive1"))
                .andExpect(status().isNotFound());
    }

    @Test
    void expiredUrl_returns410() throws Exception {
        when(redirectService.getRedirect(eq("expired1"), any())).thenReturn(RedirectResult.expired());

        mockMvc.perform(get("/r/expired1"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.errorCode").value("SHORT_URL_EXPIRED"));
    }
}
