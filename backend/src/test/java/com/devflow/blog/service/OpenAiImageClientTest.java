package com.devflow.blog.service;

import com.devflow.common.exception.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.*;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@ExtendWith(OutputCaptureExtension.class)
class OpenAiImageClientTest {
    final ObjectMapper json=new ObjectMapper();
    @Test void requestsOneLowQualityImageAndNeverFetchesProviderUrls()throws Exception{
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();byte[] bytes={1,2,3};
        server.expect(requestTo("https://api.openai.com/v1/images/generations")).andExpect(method(HttpMethod.POST))
            .andExpect(content().json("{\"model\":\"gpt-image-2.6-flare\",\"quality\":\"low\",\"size\":\"1024x1024\",\"n\":1,\"output_format\":\"jpeg\",\"output_compression\":80}"))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Rabbit and goose")))
            .andRespond(withSuccess(json.writeValueAsString(Map.of("data",List.of(Map.of("b64_json",Base64.getEncoder().encodeToString(bytes))))),MediaType.APPLICATION_JSON));
        assertArrayEquals(bytes,new OpenAiImageClient("test-key",json,builder).generate("Rabbit and goose","gpt-image-2.6-flare"));server.verify();
        var secondBuilder=RestClient.builder();var second=MockRestServiceServer.bindTo(secondBuilder).build();
        second.expect(requestTo("https://api.openai.com/v1/images/generations")).andRespond(withSuccess("{\"data\":[{\"url\":\"http://127.0.0.1/private\"}]}",MediaType.APPLICATION_JSON));
        assertThrows(ApiException.class,()->new OpenAiImageClient("test-key",json,secondBuilder).generate("question","gpt-image-2.6-flare"));second.verify();
    }
    @Test void resizesRasterTo480PixelsAndRejectsInvalidOrHugeImages()throws Exception{
        var original=new BufferedImage(1024,1024,BufferedImage.TYPE_INT_RGB);var bytes=new ByteArrayOutputStream();ImageIO.write(original,"png",bytes);
        var result=TrialImageService.resize(bytes.toByteArray());
        assertEquals(480,result.width());assertEquals(480,result.height());
        var decoded=ImageIO.read(new ByteArrayInputStream(result.bytes()));assertEquals(480,decoded.getWidth());
        assertEquals("jpg",PostImageService.extension(result.bytes()));
        assertThrows(ApiException.class,()->TrialImageService.resize("<svg onload='bad'/>".getBytes()));
        var huge=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2049,1,BufferedImage.TYPE_INT_RGB),"png",huge);
        assertThrows(ApiException.class,()->TrialImageService.resize(huge.toByteArray()));
    }
    @Test void failuresNeverExposeSecretsPromptsOrImages(CapturedOutput output){
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.openai.com/v1/images/generations")).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
            .body("{\"error\":{\"code\":\"credit_balance_exhausted\",\"message\":\"private-response-content\"}}"));
        var error=assertThrows(ApiException.class,()->new OpenAiImageClient("test-secret",json,builder).generate("private-prompt","gpt-image-2.6-flare"));
        assertEquals("AI_IMAGE_UNAVAILABLE",error.code());
        assertTrue(output.getAll().contains("HTTP 429, code=credit_balance_exhausted"));
        for(String secret:List.of("private-prompt","test-secret","private-response-content")){assertFalse(output.getAll().contains(secret));assertFalse(error.getMessage().contains(secret));}server.verify();
    }
}
