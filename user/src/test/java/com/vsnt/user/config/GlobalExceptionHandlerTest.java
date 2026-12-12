package com.vsnt.user.config;

import com.vsnt.user.controllers.TokenController;
import com.vsnt.user.services.TokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.mock;

class GlobalExceptionHandlerTest {
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new RequestBindingProbeController(),
                        new TokenController(mock(TokenService.class)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void missingAuthorizationHeaderIsUnauthorized() throws Exception {
        mockMvc.perform(get("/test/protected"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void malformedJsonIsBadRequest() throws Exception {
        mockMvc.perform(post("/test/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void missingRefreshTokenIsBadRequest() throws Exception {
        mockMvc.perform(get("/v1/token/refresh-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void missingRequiredQueryParameterIsBadRequest() throws Exception {
        mockMvc.perform(get("/test/query"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void malformedUuidHeaderIsBadRequest() throws Exception {
        mockMvc.perform(get("/test/uuid").header("X-ACCESS-KEY", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @RestController
    static class RequestBindingProbeController {
        @GetMapping("/test/protected")
        void protectedRoute(@RequestHeader("Authorization") String authorization) {
        }

        @PostMapping("/test/body")
        void body(@RequestBody Map<String, Object> request) {
        }

        @GetMapping("/test/query")
        void query(@org.springframework.web.bind.annotation.RequestParam("required") String required) {
        }

        @GetMapping("/test/uuid")
        void uuidHeader(@RequestHeader("X-ACCESS-KEY") UUID accessKey) {
        }
    }
}
