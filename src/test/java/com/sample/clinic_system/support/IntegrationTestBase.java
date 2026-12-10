package com.sample.clinic_system.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

import com.jayway.jsonpath.JsonPath;
import com.sample.clinic_system.Entity.Doctor;
import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.enums.ScheduleSource;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.repository.DoctorRepository;
import com.sample.clinic_system.repository.DoctorScheduleRepository;
import com.sample.clinic_system.security.RateLimitFilter;
import java.time.LocalDate;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
        "NATIONAL_ID_AES_KEY=AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=",
        "app.security.admin-username=admin",
        "app.security.admin-password=Initial123",
        "spring.sql.init.mode=never",
        "app.schedule.generation.run-on-startup=false",
        "app.schedule.generation.enabled=false",
        "app.rate-limit.public-read-per-minute=100000",
        "app.rate-limit.public-write-per-minute=100000",
        "app.rate-limit.login-per-minute=100000"
})
@AutoConfigureMockMvc
@Import(TestInfrastructure.class)
public abstract class IntegrationTestBase {
    protected static final String ADMIN_PASSWORD = "Admin12345";
    private static final AtomicInteger SEQ = new AtomicInteger();
    private static volatile boolean adminPasswordChanged;

    @Autowired protected MockMvc mvc;
    @Autowired protected MutableClock clock;
    @Autowired protected DoctorRepository doctors;
    @Autowired protected DoctorScheduleRepository schedules;
    @Autowired protected RateLimitFilter rateLimitFilter;

    protected final JsonMapper json = JsonMapper.builder().build();

    @BeforeEach
    void resetCommonState() {
        clock.set(TestInfrastructure.BASE_TIME);
        rateLimitFilter.reset();
    }

    // ===== JSON helpers =====
    protected String toJson(Object body) {
        return json.writeValueAsString(body);
    }

    protected static <T> T read(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }

    protected MockHttpServletRequestBuilder postJson(String url, Object body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(toJson(body));
    }

    // ===== Admin helpers =====
    protected MockHttpSession login(String username, String password) throws Exception {
        MvcResult r = mvc.perform(postJson("/admin/auth/login", Map.of("username", username, "password", password)))
                .andReturn();
        if (r.getResponse().getStatus() != 200) {
            throw new AssertionError("login failed: " + r.getResponse().getContentAsString());
        }
        return (MockHttpSession) r.getRequest().getSession();
    }

    /** 以初始管理者登入；第一次會先完成「首次登入變更密碼」。 */
    protected synchronized MockHttpSession admin() throws Exception {
        if (!adminPasswordChanged) {
            MockHttpSession s = login("admin", "Initial123");
            mvc.perform(put("/admin/auth/password").session(s).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(toJson(Map.of("currentPassword", "Initial123", "newPassword", ADMIN_PASSWORD))));
            adminPasswordChanged = true;
        }
        return login("admin", ADMIN_PASSWORD);
    }

    protected MockHttpServletRequestBuilder adminJson(MockHttpServletRequestBuilder builder, MockHttpSession session,
                                                      Object body) {
        builder.session(session).with(csrf());
        if (body != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(toJson(body));
        }
        return builder;
    }

    // ===== Data helpers（直接寫資料庫，供病患端測試建立醫師與診次） =====
    protected Doctor newDoctor() {
        Doctor d = new Doctor();
        d.setName("測試醫師" + SEQ.incrementAndGet());
        d.setTitle("主治醫師");
        d.setDepartment("家醫科");
        return doctors.saveAndFlush(d);
    }

    protected DoctorSchedule newSchedule(Doctor doctor, LocalDate date, TimeSlot slot, int capacity) {
        DoctorSchedule s = new DoctorSchedule();
        s.setDoctor(doctor);
        s.setScheduleDate(date);
        s.setTimeSlot(slot);
        s.setCapacity(capacity);
        s.setSource(ScheduleSource.MANUAL);
        return schedules.saveAndFlush(s);
    }

    /** 產生檢查碼正確且每次不同的身分證字號。 */
    protected static String nationalId() {
        String letters = "ABCDEFGHJKLMNPQRSTUVXYWZIO";
        Random r = new Random(System.nanoTime() + SEQ.incrementAndGet() * 7919L);
        StringBuilder s = new StringBuilder("A").append(r.nextBoolean() ? '1' : '2');
        for (int i = 0; i < 7; i++) {
            s.append(r.nextInt(10));
        }
        int n = letters.indexOf('A') + 10;
        int sum = n / 10 + (n % 10) * 9;
        for (int i = 1; i < 9; i++) {
            sum += (s.charAt(i) - '0') * (9 - i);
        }
        return s.append((10 - sum % 10) % 10).toString();
    }

    protected static String uniqueName(String prefix) {
        return prefix + SEQ.incrementAndGet();
    }

    protected static Map<String, Object> patient(String name, String nationalId, String birthDate,
                                                 String contactMode, String contact) {
        var m = new java.util.HashMap<String, Object>();
        m.put("name", name);
        m.put("nationalId", nationalId);
        m.put("birthDate", birthDate);
        if (contactMode != null) {
            m.put("contactMode", contactMode);
        }
        if (contact != null) {
            m.put("contact", contact);
        }
        return m;
    }

    protected static Map<String, Object> booking(Long scheduleId, Map<String, Object> patient) {
        return Map.of("doctorScheduleId", scheduleId, "patient", patient);
    }

    protected static Map<String, Object> identity(String name, String nationalId, String birthDate) {
        return Map.of("name", name, "nationalId", nationalId, "birthDate", birthDate);
    }
}
