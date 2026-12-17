package rw.lexora.firm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.support.ApiTestBase;

class FirmProfileIntegrationTest extends ApiTestBase {
    @Test
    void anAdministratorSavesTheFirmDetailsAndOthersCannotTouchThem() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        mvc.perform(as(get("/api/v1/admin/firm-profile"), token(user("LAWYER")))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/admin/firm-profile"), admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.name").value("LEXORA"));

        mvc.perform(as(put("/api/v1/admin/firm-profile"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'name':' ','address':'','phone':'','email':'','vatNumber':''}"))).andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/v1/admin/firm-profile"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'name':'Kigali Law Partners','address':'KG 7 Ave\\nKigali','phone':'+250 788 000 000','email':'bad','vatNumber':''}"))).andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/v1/admin/firm-profile"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'name':'Kigali Law Partners','address':'KG 7 Ave\\nKigali','phone':'+250 788 000 000','email':'office@klp.rw','vatNumber':'123456789'}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.vatNumber").value("123456789"));
        mvc.perform(as(get("/api/v1/admin/firm-profile"), admin)).andExpect(jsonPath("$.data.name").value("Kigali Law Partners"));
    }
}
