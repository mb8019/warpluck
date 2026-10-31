package io.github.mb8019.warpluck.bluearchive;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// 미래시 새 학생 그림 주소: 있으면 webp와 긴 캐시, 없으면 404
@SpringBootTest(properties = {"warpluck.ai.api-key=", "warpluck.limbus.enabled=false", "warpluck.enka.enabled=false", "warpluck.codes.enabled=false",
        "warpluck.bluearchive.enabled=false", "warpluck.ggst.enabled=false"})
@AutoConfigureMockMvc
class StudentImageEndpointTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private StudentImages studentImages;

    @Test
    void servesTheStudentPictureWithALongCache() throws Exception {
        byte[] picture = "RIFF0000WEBPpicture".getBytes();
        when(studentImages.image(anyString())).thenReturn(Optional.empty());
        when(studentImages.image("26017")).thenReturn(Optional.of(picture));

        mockMvc.perform(get("/api/bluearchive/students/26017.webp"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/webp"))
                .andExpect(header().string("Cache-Control", "max-age=604800, public"))
                .andExpect(content().bytes(picture));
        mockMvc.perform(get("/api/bluearchive/students/10153.webp"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "max-age=600"));
    }
}
