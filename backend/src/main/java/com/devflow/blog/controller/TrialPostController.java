package com.devflow.blog.controller;
import com.devflow.auth.domain.Actor;
import com.devflow.blog.domain.ManagedPost;
import com.devflow.blog.dto.AiDraftDtos.Draft;
import com.devflow.blog.service.*;
import com.devflow.common.response.ApiResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController @RequestMapping("/api/user")
public class TrialPostController {
    private final TrialPostService service;private final TrialImageService images;
    public TrialPostController(TrialPostService service,TrialImageService images){this.service=service;this.images=images;}
    @GetMapping("/ai-policy") public ApiResponse<TrialAiPolicy.Policy> policy(@AuthenticationPrincipal Actor actor){return new ApiResponse<>(service.policy(actor));}
    @PostMapping("/ai-posts") public ApiResponse<ManagedPost> publish(@Valid @RequestBody TrialPostService.Publish input,@AuthenticationPrincipal Actor actor){return new ApiResponse<>(service.publish(input,actor));}
    @GetMapping("/ai-images/policy") public ApiResponse<TrialImageService.Policy> imagePolicy(@AuthenticationPrincipal Actor actor){return new ApiResponse<>(images.policy(actor));}
    @PostMapping("/ai-images") public ApiResponse<TrialImageService.Generated> generateImage(@Valid @RequestBody TrialPostService.Publish input,@AuthenticationPrincipal Actor actor){return new ApiResponse<>(images.generate(input.question(),actor));}
    @PostMapping("/ai-images/automatic") public ApiResponse<TrialPostService.AutomaticImage> automaticImage(@Valid @RequestBody TrialPostService.Publish input,@AuthenticationPrincipal Actor actor){return new ApiResponse<>(service.prepareImage(input,actor));}
    @PostMapping(value="/ai-posts/with-images",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ManagedPost> publishWithImage(@Valid @RequestPart("post") TrialPostService.Publish input,@RequestPart("imageIds") List<String> ids,@RequestPart("images") List<MultipartFile> files,@AuthenticationPrincipal Actor actor)throws IOException{return new ApiResponse<>(service.publishWithImage(input,ids,files,actor));}
    @GetMapping("/posts") public ApiResponse<List<ManagedPost>> mine(@AuthenticationPrincipal Actor actor){return new ApiResponse<>(service.mine(actor));}
    @GetMapping("/posts/{id}") public ApiResponse<ManagedPost> find(@PathVariable long id,@AuthenticationPrincipal Actor actor){return new ApiResponse<>(service.find(id,actor));}
    @GetMapping("/posts/{id}/ai-draft") public ApiResponse<Draft> attribution(@PathVariable long id,@AuthenticationPrincipal Actor actor){return new ApiResponse<>(service.attribution(id,actor));}
    @PutMapping("/posts/{id}") public ApiResponse<ManagedPost> edit(@PathVariable long id,@Valid @RequestBody TrialPostService.Edit input,@AuthenticationPrincipal Actor actor){return new ApiResponse<>(service.edit(id,input,actor));}
    @DeleteMapping("/posts/{id}") public ApiResponse<Void> delete(@PathVariable long id,@AuthenticationPrincipal Actor actor){service.delete(id,actor);return new ApiResponse<>(null);}
}
