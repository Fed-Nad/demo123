package com.sample.clinic_system;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sample.clinic_system.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

class ClinicSystemApplicationTests extends IntegrationTestBase {

    @Test
    void contextLoadsAndMigrationsApply() throws Exception {
        mvc.perform(get("/clinic/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timeSlots.length()").value(3));
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }
}
