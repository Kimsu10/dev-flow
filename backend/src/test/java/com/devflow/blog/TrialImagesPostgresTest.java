package com.devflow.blog;

import com.devflow.auth.config.SecurityConfig;
import com.devflow.auth.domain.Actor;
import com.devflow.auth.mapper.AccountMapper;
import com.devflow.blog.dto.AiDraftDtos.Research;
import com.devflow.blog.mapper.*;
import com.devflow.blog.service.*;
import com.devflow.common.exception.ApiException;
import com.fasterxml.jackson.databind.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @SpringBootTest(properties={"TEST_USER_DAILY_AI_IMAGES=500","TEST_USER_IMAGE_MODEL=gpt-image-2.6-flare","TEST_USER_DAILY_AI_REQUESTS=50"}) @AutoConfigureMockMvc(print=MockMvcPrint.NONE)
class TrialImagesPostgresTest {
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcTemplate jdbc;@Autowired AccountMapper accounts;
    @Autowired TrialImageMapper images;@Autowired TrialAiMapper posts;
    @MockitoBean AiImageClient client;@MockitoBean AiResearchClient research;@MockitoBean PostImageStorage storage;
    Actor user,other,admin;byte[] png;
    @BeforeEach void fixture()throws Exception{
        user=account("USER");other=account("USER");admin=account("ADMIN");
        var output=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(1024,1024,BufferedImage.TYPE_INT_RGB),"png",output);png=output.toByteArray();
        when(client.generate(anyString(),anyString())).thenReturn(png);
        when(research.researchTrialWithImage(anyString())).thenReturn(new Research("# Friends\n\nAn original story.",List.of()));
    }
    Actor account(String role){String name="image-trial-"+UUID.randomUUID();return new Actor(accounts.create(name,name+"@example.test","unused",role),name,role);}
    @AfterEach void cleanup(){for(var actor:List.of(user,other,admin)){
        jdbc.update("DELETE FROM blog.trial_ai_images WHERE author_id=?",actor.id());
        jdbc.update("DELETE FROM blog.post_images WHERE post_id IN (SELECT id FROM blog.posts WHERE author_id=?)",actor.id());
        jdbc.update("DELETE FROM blog.posts WHERE author_id=?",actor.id());jdbc.update("DELETE FROM blog.ai_drafts WHERE author_id=?",actor.id());
        jdbc.update("DELETE FROM blog.trial_ai_image_usage WHERE account_id=?",actor.id());jdbc.update("DELETE FROM blog.trial_ai_usage WHERE account_id=?",actor.id());jdbc.update("DELETE FROM blog.accounts WHERE id=?",actor.id());
    }}
    Map<String,Object> question(){return Map.of("question","Rabbit and goose story","publicQuestionAccepted",true,"model","expensive-override","quality","high","size","4096x4096","n",100);}
    ResultActions request(MockHttpServletRequestBuilder builder,Object body,Actor actor)throws Exception{
        if(actor!=null)builder.with(authentication(SecurityConfig.authentication(actor)));builder.with(csrf());
        if(body!=null)builder.contentType("application/json").content(json.writeValueAsBytes(body));return mvc.perform(builder);
    }
    JsonNode data(ResultActions result)throws Exception{return json.readTree(result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");}
    JsonNode generate()throws Exception{return data(request(post("/api/user/ai-images"),question(),user));}
    MockMultipartHttpServletRequestBuilder publication(JsonNode image)throws Exception{
        return multipart("/api/user/ai-posts/with-images")
            .file(new MockMultipartFile("post","post.json","application/json",json.writeValueAsBytes(question())))
            .file(new MockMultipartFile("imageIds","ids.json","application/json",json.writeValueAsBytes(List.of(image.path("id").asText()))))
            .file(new MockMultipartFile("images",image.path("id").asText(),"image/jpeg",Base64.getDecoder().decode(image.path("base64").asText())));
    }
    @Test void countsOnlySuccessfulGenerationsAndHardCapsUserLimitAtFive()throws Exception{
        when(client.generate(anyString(),anyString())).thenThrow(new ApiException(HttpStatus.BAD_GATEWAY,"AI_IMAGE_UNAVAILABLE","test"));
        for(int i=0;i<3;i++)request(post("/api/user/ai-images"),question(),user).andExpect(status().isBadGateway());
        assertEquals(0,images.used(user.id()));
        doReturn(png).when(client).generate(anyString(),anyString());
        for(int i=0;i<5;i++){var image=generate();assertEquals(480,image.path("width").asInt());assertEquals("image/jpeg",image.path("contentType").asText());}
        request(post("/api/user/ai-images"),question(),user).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error.code").value("AI_IMAGE_DAILY_LIMIT"));
        var policy=data(request(get("/api/user/ai-images/policy"),null,user));assertEquals(5,policy.path("dailyRequests").asInt());assertEquals(5,policy.path("used").asInt());assertEquals(0,posts.used(user.id()));
        verify(client,times(8)).generate(eq("Rabbit and goose story"),eq("gpt-image-2.6-flare"));verifyNoInteractions(storage,research);
    }
    @Test void uploadsOnlyOnPublicationAndRepeatedSubmissionDoesNotRegenerateOrDoubleCount()throws Exception{
        var image=generate();verifyNoInteractions(storage);assertEquals(0,posts.used(user.id()));
        var saved=data(request(publication(image),null,user));long id=saved.path("id").asLong();
        assertTrue(saved.path("contentMarkdown").asText().contains("/api/posts/"+id+"/images/"+image.path("id").asText()));
        assertEquals(1,images.used(user.id()));assertEquals(1,posts.used(user.id()));
        var repeated=data(request(publication(image),null,user));assertEquals(id,repeated.path("id").asLong());assertEquals(1,posts.used(user.id()));
        var key=org.mockito.ArgumentCaptor.forClass(String.class);verify(storage).put(key.capture(),any(),eq("image/jpeg"));
        assertTrue(key.getValue().matches("\\d{4}/체험용/\\d{2}/체험용_\\d{17}\\.jpg"));
        verify(research,times(1)).researchTrialWithImage("Rabbit and goose story");verify(client,times(1)).generate(anyString(),anyString());
        var detail=data(request(get("/api/posts/"+id),null,null));assertEquals("Rabbit and goose story",detail.path("aiAttribution").path("question").asText());
    }
    @Test void rejectsForeignOrTamperedFilesAndRequiresUserConsentAndCsrf()throws Exception{
        request(post("/api/user/ai-images"),question(),admin).andExpect(status().isForbidden());request(post("/api/user/ai-images"),question(),null).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/user/ai-images").with(authentication(SecurityConfig.authentication(user))).contentType("application/json").content(json.writeValueAsBytes(question()))).andExpect(status().isForbidden());
        request(post("/api/user/ai-images"),Map.of("question","story","publicQuestionAccepted",false),user).andExpect(status().isBadRequest());
        var image=generate();request(publication(image),null,other).andExpect(status().isNotFound());
        var tampered=image.deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)tampered).put("base64",Base64.getEncoder().encodeToString(png));
        request(publication(tampered),null,user).andExpect(status().isBadRequest());
        verifyNoInteractions(research,storage);assertEquals(0,posts.used(user.id()));
    }
    @Test void failedS3SavePreservesImageAndCachedDraftAndDoesNotCountPublication()throws Exception{
        var image=generate();doThrow(new ApiException(HttpStatus.BAD_GATEWAY,"IMAGE_UPLOAD_FAILED","test")).when(storage).put(anyString(),any(),anyString());
        request(publication(image),null,user).andExpect(status().isBadGateway());assertEquals(0,posts.used(user.id()));assertEquals(1,images.used(user.id()));
        var row=images.find(image.path("id").asText(),user.id());assertNull(row.postId());assertNotNull(row.aiDraftId());
        reset(storage);data(request(publication(image),null,user));assertEquals(1,posts.used(user.id()));assertEquals(1,images.used(user.id()));
        verify(research,times(1)).researchTrialWithImage(anyString());verify(client,times(1)).generate(anyString(),anyString());
    }
    @Test void concurrentImageCountersCannotExceedFiveAndPreviousDayDoesNotCount()throws Exception{
        jdbc.update("INSERT INTO blog.trial_ai_image_usage VALUES(?,(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date-1,5)",user.id());assertEquals(0,images.used(user.id()));
        jdbc.update("INSERT INTO blog.trial_ai_image_usage VALUES(?,(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date,4)",user.id());
        try(var pool=Executors.newFixedThreadPool(8)){
            var tasks=new ArrayList<Future<Integer>>();for(int i=0;i<8;i++)tasks.add(pool.submit(()->images.consume(user.id(),5)));
            int accepted=0;for(var task:tasks)if(task.get(15,TimeUnit.SECONDS)!=null)accepted++;assertEquals(1,accepted);assertEquals(5,images.used(user.id()));
        }
    }
    @Test void imageAllowanceRemainsIndependentAfterFiftyPublishedPosts()throws Exception{
        jdbc.update("INSERT INTO blog.trial_ai_usage VALUES(?,(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date,50)",user.id());
        generate();assertEquals(1,images.used(user.id()));assertEquals(50,posts.used(user.id()));
        verifyNoInteractions(research,storage);
    }
    @Test void busyImageRequestDoesNotCallProviderOrConsumeAllowance()throws Exception{
        var started=new CountDownLatch(1);var finish=new CountDownLatch(1);
        when(client.generate(anyString(),anyString())).thenAnswer(call->{started.countDown();assertTrue(finish.await(10,TimeUnit.SECONDS));return png;});
        try(var pool=Executors.newSingleThreadExecutor()){
            var first=pool.submit(()->generate());
            try {
                assertTrue(started.await(10,TimeUnit.SECONDS));
                request(post("/api/user/ai-images"),question(),user).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error.code").value("AI_IMAGE_BUSY"));
                assertEquals(0,images.used(user.id()));
            }finally{finish.countDown();}
            assertEquals(480,first.get(15,TimeUnit.SECONDS).path("width").asInt());assertEquals(1,images.used(user.id()));
            verify(client,times(1)).generate(anyString(),anyString());
        }
    }
    @Test void automaticImageUsesModelDecisionAndKeepsTheOriginalQuestionForPublication()throws Exception{
        when(research.planTrialImage("Rabbit and goose story")).thenReturn("An illustration of two animal friends playing together");
        var image=data(request(post("/api/user/ai-images/automatic"),question(),user)).path("image");
        assertEquals("Rabbit and goose story",image.path("question").asText());assertEquals(1,images.used(user.id()));assertEquals(0,posts.used(user.id()));
        verify(client).generate("An illustration of two animal friends playing together","gpt-image-2.6-flare");
        var saved=data(request(publication(image),null,user));
        assertTrue(saved.path("contentMarkdown").asText().contains("/images/"+image.path("id").asText()));assertEquals(1,posts.used(user.id()));
    }
    @Test void modelCanPublishTextWithoutUsingImagesEvenWhenImageAllowanceIsExhausted()throws Exception{
        jdbc.update("INSERT INTO blog.trial_ai_image_usage VALUES(?,(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date,5)",user.id());
        var input=Map.of("question","Explain dependency injection using text only","publicQuestionAccepted",true);
        when(research.planTrialImage(anyString())).thenReturn(null);
        var prepared=data(request(post("/api/user/ai-images/automatic"),input,user));assertTrue(prepared.path("image").isNull());
        when(research.researchTrial(anyString())).thenReturn(new Research("# Dependency injection\n\nAn explanation.",List.of()));
        data(request(post("/api/user/ai-posts"),input,user));assertEquals(1,posts.used(user.id()));assertEquals(5,images.used(user.id()));
        verifyNoInteractions(client,storage);
    }
    @Test void requiredImageDoesNotSilentlyBecomeATextOnlyPostWhenTheImageLimitIsReached()throws Exception{
        jdbc.update("INSERT INTO blog.trial_ai_image_usage VALUES(?,(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date,5)",user.id());
        when(research.planTrialImage(anyString())).thenReturn("An original illustration");
        request(post("/api/user/ai-images/automatic"),question(),user).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.error.code").value("AI_IMAGE_DAILY_LIMIT"));
        assertEquals(0,posts.used(user.id()));assertEquals(5,images.used(user.id()));verifyNoInteractions(client,storage);
    }
    @Test void automaticPlanningRequiresConsentCsrfAndUserRoleAndCannotBypassThePostLimit()throws Exception{
        request(post("/api/user/ai-images/automatic"),question(),admin).andExpect(status().isForbidden());
        request(post("/api/user/ai-images/automatic"),question(),null).andExpect(status().isUnauthorized());
        request(post("/api/user/ai-images/automatic"),Map.of("question","Draw a rabbit","publicQuestionAccepted",false),user).andExpect(status().isBadRequest());
        mvc.perform(post("/api/user/ai-images/automatic").with(authentication(SecurityConfig.authentication(user))).contentType("application/json").content(json.writeValueAsBytes(question()))).andExpect(status().isForbidden());
        jdbc.update("INSERT INTO blog.trial_ai_usage VALUES(?,(CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Seoul')::date,50)",user.id());
        request(post("/api/user/ai-images/automatic"),question(),user).andExpect(status().isTooManyRequests());verifyNoInteractions(research,client,storage);
    }
}
