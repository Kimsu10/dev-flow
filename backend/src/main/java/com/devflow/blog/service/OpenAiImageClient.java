package com.devflow.blog.service;

import com.devflow.common.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.*;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;

@Component
public class OpenAiImageClient implements AiImageClient {
    private static final Logger log=LoggerFactory.getLogger(OpenAiImageClient.class);
    private static final Set<String> SAFE_CODES=Set.of("invalid_api_key","model_not_found","insufficient_quota","rate_limit_exceeded","credit_balance_exhausted","content_policy_violation");
    private final String key;
    private final ObjectMapper json;
    private final RestClient client;
    @org.springframework.beans.factory.annotation.Autowired
    public OpenAiImageClient(@Value("${OPENAI_API_KEY:}") String key,ObjectMapper json){this(key,json,RestClient.builder().requestFactory(factory()));}
    OpenAiImageClient(String key,ObjectMapper json,RestClient.Builder builder){this.key=key;this.json=json;this.client=builder.baseUrl("https://api.openai.com/v1").build();}
    private static JdkClientHttpRequestFactory factory(){
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(150));return factory;
    }
    @Override public byte[] generate(String question,String model){
        if(key.isBlank())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"AI_NOT_CONFIGURED","AI 연결이 설정되지 않았습니다.");
        try {
            String raw=client.post().uri("/images/generations").header("Authorization","Bearer "+key)
                .body(Map.of("model",model,"prompt","Create one illustration for the visual subject of this request. Story or article writing is handled separately; focus on the picture. Do not add captions unless text inside the image is explicitly requested.\n\n"+question,"quality","low","size","1024x1024","n",1,"output_format","jpeg","output_compression",80))
                .retrieve().body(String.class);
            if(raw==null || raw.length()>8_000_000)throw unavailable();
            var data=json.readTree(raw).path("data");
            if(!data.isArray() || data.size()!=1)throw unavailable();
            String encoded=data.get(0).path("b64_json").asText();
            if(encoded.isBlank() || encoded.length()>7_000_000)throw unavailable();
            byte[] bytes=Base64.getDecoder().decode(encoded);
            if(bytes.length==0 || bytes.length>5*1024*1024)throw unavailable();
            return bytes;
        } catch(ApiException e){throw e;}
        catch(RestClientResponseException e){
            String code="unclassified";
            try {String body=e.getResponseBodyAsString();if(body.length()<100_000){String candidate=json.readTree(body).path("error").path("code").asText();if(SAFE_CODES.contains(candidate))code=candidate;}}catch(Exception ignored){}
            log.warn("OpenAI image generation failed: HTTP {}, code={}",e.getStatusCode().value(),code);
            throw unavailable();
        } catch(Exception e){
            // Never log provider bodies, headers, prompts, image data or exception messages.
            log.warn("OpenAI image generation failed: reason=TRANSPORT_OR_INVALID_IMAGE_RESPONSE");throw unavailable();
        }
    }
    private static ApiException unavailable(){return new ApiException(HttpStatus.BAD_GATEWAY,"AI_IMAGE_UNAVAILABLE","이미지 생성에 실패했습니다. 잠시 후 다시 시도하세요.");}
}
