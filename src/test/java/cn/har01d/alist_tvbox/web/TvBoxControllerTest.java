package cn.har01d.alist_tvbox.web;

import cn.har01d.alist_tvbox.config.RestErrorHandler;
import cn.har01d.alist_tvbox.entity.DeviceRepository;
import cn.har01d.alist_tvbox.service.CatT4BridgeService;
import cn.har01d.alist_tvbox.service.SettingService;
import cn.har01d.alist_tvbox.service.SubscriptionService;
import cn.har01d.alist_tvbox.service.TvBoxService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class TvBoxControllerTest {
    @Mock
    private TvBoxService tvBoxService;
    @Mock
    private SubscriptionService subscriptionService;
    @Mock
    private DeviceRepository deviceRepository;
    @Mock
    private SettingService settingService;
    @Mock
    private CatT4BridgeService catT4BridgeService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        TvBoxController controller = new TvBoxController(
                tvBoxService,
                subscriptionService,
                deviceRepository,
                settingService,
                catT4BridgeService
        );
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new RestErrorHandler())
                .build();
    }


    @Test
    void m3u8ShouldReadIdQueryParameter() throws Exception {
        when(tvBoxService.m3u8("1$2$3")).thenReturn("#EXTM3U");

        mockMvc.perform(get("/m3u8/test-token").param("id", "1$2$3"))
                .andExpect(status().isOk())
                .andExpect(content().string("#EXTM3U"));

        verify(subscriptionService).checkToken("test-token");
        verify(tvBoxService).m3u8("1$2$3");
    }

    @Test
    void nodeServesBridgedManifest() throws Exception {
        // 猫影视 T4 桥:命中桥产物直接返回,不经磁盘分发
        when(catT4BridgeService.serve("test-token", "custom/spiders.json")).thenReturn("[{\"key\":\"t4_YouTube\"}]");

        mockMvc.perform(get("/node/test-token/custom/spiders.json"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("t4_YouTube")));

        verify(catT4BridgeService).serve("test-token", "custom/spiders.json");
    }

    @Test
    void nodeFallsBackWhenBridgeMisses() throws Exception {
        when(catT4BridgeService.serve("test-token", "index.config.js")).thenReturn(null);

        mockMvc.perform(get("/node/test-token/index.config.js"))
                .andExpect(status().isOk());

        verify(subscriptionService).node("index.config.js");
    }
}
