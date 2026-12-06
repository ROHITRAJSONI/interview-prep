package com.example.transfer;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(TransferController.class)
@Import({TransferService.class, ApiErrors.class})
class TransferControllerTest {
    @Autowired MockMvc mvc;

    static final String OK = "{\"fromAccount\":\"A\",\"toAccount\":\"B\",\"amount\":10.50,\"currency\":\"USD\"}";

    @Test
    void validRequestCreates() throws Exception {
        mvc.perform(post("/api/transfers").header("Idempotency-Key", "k1")
                .contentType(MediaType.APPLICATION_JSON).content(OK))
           .andExpect(status().isCreated())
           .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void sameKeySamePayloadReturnsSameTransfer() throws Exception {
        String first = mvc.perform(post("/api/transfers").header("Idempotency-Key", "k2")
                .contentType(MediaType.APPLICATION_JSON).content(OK))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(post("/api/transfers").header("Idempotency-Key", "k2")
                .contentType(MediaType.APPLICATION_JSON).content(OK))
           .andExpect(content().json(first));
    }

    @Test
    void sameKeyDifferentPayloadRejected() throws Exception {
        mvc.perform(post("/api/transfers").header("Idempotency-Key", "k3")
                .contentType(MediaType.APPLICATION_JSON).content(OK));
        mvc.perform(post("/api/transfers").header("Idempotency-Key", "k3")
                .contentType(MediaType.APPLICATION_JSON).content(OK.replace("10.50", "99")))
           .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void negativeAmountIs400() throws Exception {
        mvc.perform(post("/api/transfers").header("Idempotency-Key", "k4")
                .contentType(MediaType.APPLICATION_JSON).content(OK.replace("10.50", "-1")))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.errors.amount").exists());
    }
}
