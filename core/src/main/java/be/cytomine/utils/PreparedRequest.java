package be.cytomine.utils;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import lombok.Getter;
import lombok.Setter;
import org.apache.commons.lang3.NotImplementedException;
import org.cytomine.common.exceptions.ServerException;
import org.springframework.cloud.gateway.mvc.ProxyExchange;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestTemplate;

import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

@Getter
@Setter
public class PreparedRequest {

    private String scheme;

    private String host;

    private int port;

    private String path;

    private LinkedHashMap<String, Object> queryParameters;

    private HttpHeaders headers;

    private HttpMethod method;

    private Object body;

    public PreparedRequest() {
        queryParameters = new LinkedHashMap<>();
        headers = new HttpHeaders();
        path = "";
    }

    public void setUrl(String url) {
        URI uri = null;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new ServerException(e.getMessage(), e.getCause());
        }
        this.scheme = uri.getScheme();
        this.host = uri.getHost();
        this.port = uri.getPort();
        this.path = uri.getPath();
        this.headers.add(HttpHeaders.HOST, this.host);
    }

    public void addQueryParameter(String key, Object value) {
        this.queryParameters.put(key, value);
    }


    public void addPathFragment(String fragment) {
        if (fragment == null || fragment.isEmpty()) {
            return;
        }
        fragment = org.apache.commons.lang3.StringUtils.strip(fragment, "/");
        this.path += "/" + fragment;
    }

    public String getQuery() {
        return this.queryParameters.entrySet()
            .stream()
            .filter(e -> e.getValue() != null && !e.getValue().toString().isEmpty())
            .map(e -> e.getKey() + "=" + e.getValue())
            .collect(Collectors.joining("&"));
    }

    public URI getURI() {
        try {
            URI uri = new URI(
                this.scheme, null, this.host, this.port, this.path, this.getQuery(),
                null
            );
            // Encode non-ASCII UTF-8 bytes without normalising the filename.
            // URI.toASCIIString() cannot be used here: it normalises to NFC first, which
            // rewrites a decomposed name such as "cafe" + U+0301 into a different one.
            StringBuilder ascii = new StringBuilder();
            for (byte b : uri.toString().getBytes(StandardCharsets.UTF_8)) {
                int value = b & 0xff;
                if (value < 128) {
                    ascii.append((char) value);
                } else {
                    ascii.append('%');
                    ascii.append("0123456789ABCDEF".charAt(value >>> 4));
                    ascii.append("0123456789ABCDEF".charAt(value & 15));
                }
            }
            return new URI(ascii.toString());
        } catch (URISyntaxException e) {
            throw new ServerException(e.getMessage(), e.getCause());
        }
    }

    public void setJsonBody(JsonObject body) {
        this.body = JsonObject.toJsonString(
            body.entrySet()
                .stream()
                .filter(e -> e.getValue() != null && !e.getValue().toString().isEmpty())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
        );
    }

    public <T> T toObject(Class<T> returnType) {
        if (method.equals(GET)) {
            return new RestTemplate().getForObject(this.getURI(), returnType);
        } else if (method.equals(POST)) {
            return new RestTemplate().postForObject(this.getURI(), this.body, returnType);
        }
        throw new NotImplementedException("toObject is not implemented for method: " + method);
    }

    private static final List<String> CORS_HEADERS = List.of(
        "access-control-allow-origin",
        "access-control-allow-methods",
        "access-control-allow-headers",
        "access-control-allow-credentials",
        "access-control-expose-headers",
        "access-control-max-age"
    );

    private <T> ResponseEntity<T> stripCorsHeaders(ResponseEntity<T> response) {
        HttpHeaders newHeaders = new HttpHeaders();
        response.getHeaders().forEach((name, values) -> {
            if (!CORS_HEADERS.contains(name.toLowerCase())) {
                newHeaders.addAll(name, values);
            }
        });
        return new ResponseEntity<>(response.getBody(), newHeaders, response.getStatusCode());
    }

    public <T> ResponseEntity<T> toResponseEntity(ProxyExchange<T> proxy, Class<T> returnType) {
        // Always use RestTemplate to avoid ProxyExchange forwarding the Origin header,
        // which causes PIMS to add duplicate CORS headers.
        ResponseEntity<T> response;
        if (method.equals(GET)) {
            HttpEntity<?> request = new HttpEntity<>(this.headers);
            response = new RestTemplate().exchange(this.getURI(), this.method, request, returnType);
        } else if (method.equals(POST)) {
            HttpEntity<?> request = new HttpEntity<>(this.body, this.headers);
            response = new RestTemplate().exchange(this.getURI(), this.method, request, returnType);
        } else {
            throw new NotImplementedException(
                "toResponseEntity is not implemented for method: " + method);
        }
        return stripCorsHeaders(response);


    }
}
