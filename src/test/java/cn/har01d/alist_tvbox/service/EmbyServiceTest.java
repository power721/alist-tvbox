package cn.har01d.alist_tvbox.service;

import cn.har01d.alist_tvbox.dto.emby.EmbyInfo;
import cn.har01d.alist_tvbox.dto.emby.EmbyItem;
import cn.har01d.alist_tvbox.dto.emby.EmbyItems;
import cn.har01d.alist_tvbox.entity.Emby;
import cn.har01d.alist_tvbox.entity.EmbyRepository;
import cn.har01d.alist_tvbox.entity.SettingRepository;
import cn.har01d.alist_tvbox.tvbox.MovieDetail;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbyServiceTest {
    private final EmbyService embyService = new EmbyService(
            Mockito.mock(EmbyRepository.class),
            new RestTemplateBuilder(),
            new ObjectMapper(),
            Mockito.mock(SettingRepository.class),
            Mockito.mock(cn.har01d.alist_tvbox.config.AppProperties.class),
            Mockito.mock(ProxyService.class)
    );

    @Test
    void searchShouldUseOfficialSearchTermParameterAndEncodeValue() {
        RestTemplate restTemplate = Mockito.mock(RestTemplate.class);
        ReflectionTestUtils.setField(embyService, "restTemplate", restTemplate);
        EmbyItems items = new EmbyItems();
        items.setItems(List.of());
        Mockito.when(restTemplate.exchange(Mockito.any(URI.class), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class)))
                .thenReturn(ResponseEntity.ok(items));

        Emby emby = new Emby();
        emby.setId(1);
        emby.setName("Emby");
        emby.setUrl("http://127.0.0.1:8096");
        emby.setClientName("Yamby");
        emby.setClientVersion("1.5.7.18");
        emby.setDeviceName("AList TvBox");
        emby.setDeviceId("device-1");
        EmbyInfo info = new EmbyInfo();
        EmbyInfo.User user = new EmbyInfo.User();
        user.setId("user-1");
        info.setUser(user);
        info.setAccessToken("token");

        List<MovieDetail> result = ReflectionTestUtils.invokeMethod(embyService, "search", emby, info, "#窨井盖", "Movie");

        ArgumentCaptor<URI> captor = ArgumentCaptor.forClass(URI.class);
        Mockito.verify(restTemplate).exchange(captor.capture(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class));
        String query = captor.getValue().getRawQuery();
        assertThat(query).contains("SearchTerm=" + URLEncoder.encode("#窨井盖", StandardCharsets.UTF_8));
        assertThat(query).doesNotContain("searchTerm=");
        assertThat(query).contains("IncludeItemTypes=Movie");
        assertThat(result).isEmpty();
    }

    @Test
    void getMovieDetailShouldFormatRatingToOneDecimal() {
        Emby emby = new Emby();
        emby.setId(1);
        emby.setName("Emby");
        emby.setUrl("http://127.0.0.1:8096");

        EmbyItem item = new EmbyItem();
        item.setId("movie-id");
        item.setName("Movie");
        item.setType("Movie");
        item.setRating(7.783511685076998);

        MovieDetail movie = ReflectionTestUtils.invokeMethod(embyService, "getMovieDetail", item, emby);

        assertThat(movie.getVod_remarks()).isEqualTo("7.8");
    }

    @Test
    void getMovieDetailShouldHideZeroRating() {
        Emby emby = new Emby();
        emby.setId(1);
        emby.setName("Emby");
        emby.setUrl("http://127.0.0.1:8096");

        EmbyItem item = new EmbyItem();
        item.setId("movie-id");
        item.setName("Movie");
        item.setType("Movie");
        item.setRating(0.0);

        MovieDetail movie = ReflectionTestUtils.invokeMethod(embyService, "getMovieDetail", item, emby);

        assertThat(movie.getVod_remarks()).isEmpty();
    }

    private EmbyInfo buildInfo() {
        EmbyInfo info = new EmbyInfo();
        EmbyInfo.User user = new EmbyInfo.User();
        user.setId("user-1");
        info.setUser(user);
        info.setAccessToken("token");
        return info;
    }

    private Emby buildEmby() {
        Emby emby = new Emby();
        emby.setId(1);
        emby.setName("Emby");
        emby.setUrl("http://127.0.0.1:8096");
        emby.setClientName("Yamby");
        emby.setClientVersion("1.5.7.18");
        emby.setDeviceName("AList TvBox");
        emby.setDeviceId("device-1");
        return emby;
    }

    @Test
    void getEmbyInfoShouldAuthenticateWithJsonCredentials() {
        RestTemplate restTemplate = Mockito.mock(RestTemplate.class);
        ReflectionTestUtils.setField(embyService, "restTemplate", restTemplate);
        Emby emby = buildEmby();
        emby.setUsername("harold");
        emby.setPassword("secret");
        EmbyItems views = new EmbyItems();
        views.setItems(List.of());
        Mockito.when(restTemplate.exchange(Mockito.anyString(), Mockito.eq(HttpMethod.POST), Mockito.any(), Mockito.eq(EmbyInfo.class)))
                .thenReturn(ResponseEntity.ok(buildInfo()));
        Mockito.when(restTemplate.exchange(Mockito.anyString(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class)))
                .thenReturn(ResponseEntity.ok(views));

        ReflectionTestUtils.invokeMethod(embyService, "getEmbyInfo", emby);

        ArgumentCaptor<HttpEntity> captor = ArgumentCaptor.forClass(HttpEntity.class);
        Mockito.verify(restTemplate).exchange(Mockito.anyString(), Mockito.eq(HttpMethod.POST), captor.capture(), Mockito.eq(EmbyInfo.class));
        assertThat(captor.getValue().getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
        assertThat(captor.getValue().getBody()).isEqualTo(Map.of("Username", "harold", "Pw", "secret"));
    }

    @Test
    void getAllShouldUseLowercaseShowsPathByDefault() {
        RestTemplate restTemplate = Mockito.mock(RestTemplate.class);
        ReflectionTestUtils.setField(embyService, "restTemplate", restTemplate);
        EmbyItems items = new EmbyItems();
        items.setItems(List.of());
        Mockito.when(restTemplate.exchange(Mockito.anyString(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class)))
                .thenReturn(ResponseEntity.ok(items));

        List<EmbyItem> result = ReflectionTestUtils.invokeMethod(embyService, "getAll", buildEmby(), buildInfo(), "series-1");

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(restTemplate).exchange(captor.capture(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class));
        assertThat(captor.getValue()).isEqualTo("http://127.0.0.1:8096/emby/shows/series-1/Episodes");
        assertThat(result).isEmpty();
    }

    @Test
    void getAllShouldFallBackToUppercaseShowsOn404AndRememberIt() {
        RestTemplate restTemplate = Mockito.mock(RestTemplate.class);
        ReflectionTestUtils.setField(embyService, "restTemplate", restTemplate);
        EmbyItems items = new EmbyItems();
        items.setItems(List.of());
        HttpClientErrorException notFound =
                HttpClientErrorException.NotFound.create(HttpStatus.NOT_FOUND, "Not Found", null, new byte[0], StandardCharsets.UTF_8);
        Mockito.when(restTemplate.exchange(Mockito.contains("/emby/shows/"), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class)))
                .thenThrow(notFound);
        Mockito.when(restTemplate.exchange(Mockito.contains("/emby/Shows/"), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class)))
                .thenReturn(ResponseEntity.ok(items));

        Emby emby = buildEmby();
        EmbyInfo info = buildInfo();

        List<EmbyItem> first = ReflectionTestUtils.invokeMethod(embyService, "getAll", emby, info, "series-1");
        assertThat(first).isEmpty();

        // second call goes straight to the remembered upper-case form, no extra 404
        Mockito.reset(restTemplate);
        Mockito.when(restTemplate.exchange(Mockito.anyString(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class)))
                .thenReturn(ResponseEntity.ok(items));
        ReflectionTestUtils.invokeMethod(embyService, "getAll", emby, info, "series-2");

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        Mockito.verify(restTemplate, Mockito.times(1)).exchange(captor.capture(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class));
        assertThat(captor.getValue()).isEqualTo("http://127.0.0.1:8096/emby/Shows/series-2/Episodes");
    }

    @Test
    void getAllShouldThrowOriginal404WhenBothPathFormsFail() {
        RestTemplate restTemplate = Mockito.mock(RestTemplate.class);
        ReflectionTestUtils.setField(embyService, "restTemplate", restTemplate);
        HttpClientErrorException notFound =
                HttpClientErrorException.NotFound.create(HttpStatus.NOT_FOUND, "Not Found", null, new byte[0], StandardCharsets.UTF_8);
        Mockito.when(restTemplate.exchange(Mockito.anyString(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class)))
                .thenThrow(notFound);

        EmbyInfo info = buildInfo();
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(embyService, "getAll", buildEmby(), info, "bad-sid"))
                .isInstanceOf(HttpClientErrorException.NotFound.class);
        Mockito.verify(restTemplate, Mockito.times(2)).exchange(Mockito.anyString(), Mockito.eq(HttpMethod.GET), Mockito.any(), Mockito.eq(EmbyItems.class));
    }
}
