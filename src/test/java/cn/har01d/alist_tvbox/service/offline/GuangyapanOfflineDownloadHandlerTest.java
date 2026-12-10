package cn.har01d.alist_tvbox.service.offline;

import cn.har01d.alist_tvbox.domain.DriverType;
import cn.har01d.alist_tvbox.entity.DriverAccount;
import cn.har01d.alist_tvbox.entity.DriverAccountRepository;
import cn.har01d.alist_tvbox.exception.BadRequestException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GuangyapanOfflineDownloadHandlerTest {
    private static final String FILE_LIST_URL = "https://api.guangyapan.com/userres/v1/file/get_file_list";
    private static final String TOKEN_URL = "https://account.guangyapan.com/v1/auth/token";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private DriverAccountRepository driverAccountRepository;
    @Mock
    private RestTemplateBuilder builder;
    @Mock
    private RestTemplate restTemplate;

    private GuangyapanOfflineDownloadHandler handler;
    private DriverAccount account;

    @BeforeEach
    void setUpHandler() {
        lenient().when(builder.connectTimeout(any(Duration.class))).thenReturn(builder);
        lenient().when(builder.readTimeout(any(Duration.class))).thenReturn(builder);
        lenient().when(builder.build()).thenReturn(restTemplate);
        handler = new GuangyapanOfflineDownloadHandler(driverAccountRepository, builder, objectMapper);
        account = new DriverAccount();
        account.setId(31);
        account.setType(DriverType.GUANGYA);
        account.setName("光雅账号");
        account.setToken("stale-token");
        account.setAddition("{\"refresh_token\":\"stale-refresh\"}");
    }

    /** #1101:refresh token 失效时上游返回 400 invalid_grant,必须收口为 BadRequestException 而非裸抛炸启动链路。 */
    @Test
    void refreshTokenFailureConvertsToBadRequestException() {
        when(restTemplate.exchange(eq(FILE_LIST_URL), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized", HttpHeaders.EMPTY, null, null));
        when(restTemplate.exchange(eq(TOKEN_URL), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.BAD_REQUEST, "Bad Request", HttpHeaders.EMPTY,
                        "{\"error\":\"invalid_grant\",\"error_code\":4126}".getBytes(), null));

        BadRequestException ex = assertThrows(BadRequestException.class, () -> handler.ensureOfflineFolder(account));
        assertTrue(ex.getMessage().contains("重新登录"));
    }

    /** 非 401 的接口错误同样收口为 BadRequestException,与其他三个 handler 口径一致。 */
    @Test
    void exchangeErrorConvertsToBadRequestException() {
        when(restTemplate.exchange(eq(FILE_LIST_URL), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.FORBIDDEN, "Forbidden",
                        HttpHeaders.EMPTY, "denied".getBytes(), null));

        assertThrows(BadRequestException.class, () -> handler.ensureOfflineFolder(account));
    }

    /** 刷新成功后重试请求,新 token 回写账号并入库。 */
    @Test
    void refreshesTokenAndRetries() {
        when(restTemplate.exchange(eq(FILE_LIST_URL), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenThrow(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized", HttpHeaders.EMPTY, null, null))
                .thenReturn(ResponseEntity.ok("{\"code\":0,\"data\":{\"list\":["
                        + "{\"fileName\":\"alist-tvbox-offline\",\"fileId\":\"f-101\",\"resType\":2}]}}"));
        when(restTemplate.exchange(eq(TOKEN_URL), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("{\"access_token\":\"acc-new\",\"refresh_token\":\"ref-new\"}"));

        String folderId = handler.ensureOfflineFolder(account);

        assertEquals("f-101", folderId);
        assertEquals("acc-new", account.getToken());
        assertTrue(account.getAddition().contains("ref-new"));
        verify(driverAccountRepository).save(account);
    }
}
