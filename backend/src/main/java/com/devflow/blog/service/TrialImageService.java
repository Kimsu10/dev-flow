package com.devflow.blog.service;

import com.devflow.auth.domain.Actor;
import com.devflow.blog.mapper.TrialImageMapper;
import com.devflow.common.exception.ApiException;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Semaphore;
import javax.imageio.ImageIO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

@Service
public class TrialImageService {
    public record Policy(String model,String quality,String generationSize,int storedWidth,int dailyRequests,int used) {}
    public record Generated(String id,String question,String contentType,String base64,int width,int height) {}
    record Raster(byte[] bytes,int width,int height) {}
    private final TrialImageMapper mapper;
    private final AiImageClient client;
    private final TransactionTemplate tx;
    private final String model;
    private final int limit;
    private final Semaphore slots=new Semaphore(1);
    public TrialImageService(TrialImageMapper mapper,AiImageClient client,PlatformTransactionManager transactions,
        @Value("${TEST_USER_IMAGE_MODEL:gpt-image-2.6-flare}") String model,@Value("${TEST_USER_DAILY_AI_IMAGES:5}") int limit){
        this.mapper=mapper;this.client=client;this.tx=new TransactionTemplate(transactions);this.model=model.strip();this.limit=Math.clamp(limit,1,5);
    }
    private void user(Actor actor){if(actor==null || !"USER".equals(actor.role()))throw new ApiException(HttpStatus.FORBIDDEN,"FORBIDDEN","Trial user required");}
    public Policy policy(Actor actor){user(actor);return new Policy(model,"low","1024x1024",480,limit,mapper.used(actor.id()));}
    public Generated generate(String question,Actor actor){
        return generate(question,question,actor);
    }
    public Generated generate(String question,String prompt,Actor actor){
        user(actor);
        if(mapper.used(actor.id())>=limit)throw exhausted();
        if(!slots.tryAcquire())throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"AI_IMAGE_BUSY","다른 이미지가 생성 중입니다. 잠시 후 다시 시도하세요.");
        try {
            String original=question.strip();var image=resize(client.generate(prompt,model));String id=UUID.randomUUID().toString();
            tx.executeWithoutResult(status->{
                if(mapper.consume(actor.id(),limit)==null)throw exhausted();
                mapper.insert(new TrialImageMapper.Image(id,actor.id(),original,sha(image.bytes()),image.width(),image.height(),null,null));
            });
            return new Generated(id,original,"image/jpeg",Base64.getEncoder().encodeToString(image.bytes()),image.width(),image.height());
        } finally {slots.release();}
    }
    TrialImageMapper.Image validate(String id,String question,MultipartFile file,Actor actor)throws IOException {
        user(actor);
        try {if(id==null || !UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException();}
        catch(IllegalArgumentException e){throw invalid();}
        var image=mapper.find(id,actor.id());if(image==null)throw new ApiException(HttpStatus.NOT_FOUND,"AI_IMAGE_NOT_FOUND","생성 이미지를 찾을 수 없습니다.");
        if(!image.question().equals(question.strip()))throw new ApiException(HttpStatus.BAD_REQUEST,"AI_IMAGE_QUESTION_CHANGED","이미지를 생성할 때의 질문과 현재 질문이 다릅니다. AI 글 발행을 다시 눌러 현재 질문으로 준비하세요.");
        if(file.isEmpty() || file.getSize()>5*1024*1024 || !"image/jpeg".equals(file.getContentType()) || !image.sha256().equals(sha(file.getBytes())))throw invalid();
        return image;
    }
    TrialImageMapper.Image lock(String id,Actor actor){var image=mapper.lock(id,actor.id());if(image==null)throw invalid();return image;}
    String cacheDraft(String id,long actorId,String draftId){mapper.cacheDraft(id,actorId,draftId);return mapper.find(id,actorId).aiDraftId();}
    void published(String id,long postId){mapper.published(id,postId);}
    private static String sha(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable");}}
    static Raster resize(byte[] bytes){
        try(var input=ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))){
            var readers=ImageIO.getImageReaders(input);if(!readers.hasNext())throw invalid();var reader=readers.next();
            try {
                reader.setInput(input,true,true);int width=reader.getWidth(0),height=reader.getHeight(0);
                String format=reader.getFormatName();
                if((!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg")) || width<1 || height<1 || width>2048 || height>2048)throw invalid();
                BufferedImage original=reader.read(0);int targetWidth=Math.min(480,width),targetHeight=Math.max(1,(int)Math.round((double)height*targetWidth/width));
                var scaled=new BufferedImage(targetWidth,targetHeight,BufferedImage.TYPE_INT_RGB);var graphics=scaled.createGraphics();
                try {graphics.setColor(Color.WHITE);graphics.fillRect(0,0,targetWidth,targetHeight);graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);graphics.drawImage(original,0,0,targetWidth,targetHeight,null);}finally{graphics.dispose();}
                var output=new ByteArrayOutputStream();if(!ImageIO.write(scaled,"jpeg",output))throw invalid();
                return new Raster(output.toByteArray(),targetWidth,targetHeight);
            } finally {reader.dispose();}
        }catch(IOException|RuntimeException e){throw new ApiException(HttpStatus.BAD_GATEWAY,"AI_IMAGE_UNAVAILABLE","유효한 생성 이미지를 받지 못했습니다.");}
    }
    private static ApiException exhausted(){return new ApiException(HttpStatus.TOO_MANY_REQUESTS,"AI_IMAGE_DAILY_LIMIT","오늘의 이미지 생성 횟수를 모두 사용했습니다.");}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IMAGES","생성 이미지 파일을 확인하세요.");}
}
