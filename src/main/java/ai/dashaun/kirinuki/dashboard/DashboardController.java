package ai.dashaun.kirinuki.dashboard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;
import ai.dashaun.kirinuki.content.LinkedInVariant;
import ai.dashaun.kirinuki.content.PlatformVariant;
import ai.dashaun.kirinuki.content.TikTokVariant;
import ai.dashaun.kirinuki.content.XVariant;
import ai.dashaun.kirinuki.content.YouTubeVariant;
import ai.dashaun.kirinuki.edit.DesignedEditService;
import ai.dashaun.kirinuki.edit.DesignedEditStatus;
import ai.dashaun.kirinuki.pipeline.PipelineStatus;
import ai.dashaun.kirinuki.review.ContentField;
import ai.dashaun.kirinuki.review.EditClipContentRequest;
import ai.dashaun.kirinuki.review.RegenerateFieldRequest;
import ai.dashaun.kirinuki.review.ReviewService;
import ai.dashaun.kirinuki.review.ReviewStatus;
import ai.dashaun.kirinuki.publish.SocialConnectionService;
import ai.dashaun.kirinuki.publish.SocialPostService;
import ai.dashaun.kirinuki.video.VideoResponse;
import ai.dashaun.kirinuki.video.VideoService;

@Controller
public class DashboardController {

    private final VideoService videoService;
    private final ReviewService reviewService;
    private final DesignedEditService designedEditService;
    private final KirinukiPipelineProperties properties;
    private final SocialConnectionService socialConnectionService;
    private final SocialPostService socialPostService;

    public DashboardController(VideoService videoService, ReviewService reviewService,
            DesignedEditService designedEditService, KirinukiPipelineProperties properties,
            SocialConnectionService socialConnectionService, SocialPostService socialPostService) {
        this.videoService = videoService;
        this.reviewService = reviewService;
        this.designedEditService = designedEditService;
        this.properties = properties;
        this.socialConnectionService = socialConnectionService;
        this.socialPostService = socialPostService;
    }

    @GetMapping("/")
    public String index() {
        return "landing";
    }

    @GetMapping("/studio")
    public String library(Model model) {
        model.addAttribute("videos", videoService.findAll());
        return "videos";
    }

    @PostMapping("/ingest")
    public String ingest(@RequestParam String url) {
        videoService.ingest(url);
        return "redirect:/studio";
    }

    @GetMapping("/videos/{videoId}/dashboard")
    public String dashboard(@PathVariable UUID videoId, Model model) {
        VideoResponse video = videoService.findById(videoId);
        model.addAttribute("video", video);
        if (PIPELINE.contains(video.status())) {
            model.addAttribute("steps", pipelineSteps(video.status()));
            return "processing";
        }
        model.addAttribute("clips", reviewService.review(videoId));
        model.addAttribute("fields", ContentField.values());
        model.addAttribute("editEnabled", properties.edit().enabled());
        model.addAttribute("editRenderer", properties.edit().renderer().name());
        model.addAttribute("editMultiSpeaker", properties.edit().multiSpeaker());
        model.addAttribute("socialConnections", socialConnectionService.connections());
        model.addAttribute("publications", socialPostService.list(videoId));
        return "dashboard";
    }

    @PostMapping("/videos/{videoId}/delete")
    public String delete(@PathVariable UUID videoId) {
        videoService.delete(videoId);
        return "redirect:/studio";
    }

    @PostMapping("/videos/{videoId}/dashboard/retry")
    public String retry(@PathVariable UUID videoId) {
        videoService.advance(videoId);
        return "redirect:/videos/" + videoId + "/dashboard";
    }

    @PostMapping("/videos/{videoId}/dashboard/cancel")
    public String cancel(@PathVariable UUID videoId) {
        videoService.cancelDownload(videoId);
        return "redirect:/videos/" + videoId + "/dashboard";
    }

    @PostMapping("/videos/{videoId}/dashboard/clips/{clipIndex}/edit")
    public String edit(@PathVariable UUID videoId, @PathVariable int clipIndex, ClipEditForm form) {
        reviewService.edit(videoId, clipIndex, toRequest(form));
        return redirect(videoId);
    }

    @PostMapping("/videos/{videoId}/dashboard/clips/{clipIndex}/approve")
    public String approveClip(@PathVariable UUID videoId, @PathVariable int clipIndex,
            @RequestParam(required = false) Long version) {
        reviewService.decide(videoId, clipIndex, ReviewStatus.APPROVED, version);
        return redirect(videoId);
    }

    @PostMapping("/videos/{videoId}/dashboard/clips/{clipIndex}/reject")
    public String rejectClip(@PathVariable UUID videoId, @PathVariable int clipIndex,
            @RequestParam(required = false) Long version) {
        reviewService.decide(videoId, clipIndex, ReviewStatus.REJECTED, version);
        return redirect(videoId);
    }

    @PostMapping("/videos/{videoId}/dashboard/clips/{clipIndex}/regenerate")
    public String regenerate(@PathVariable UUID videoId, @PathVariable int clipIndex,
            @RequestParam ContentField field, @RequestParam(required = false) String platform,
            @RequestParam(required = false) Long version) {
        reviewService.regenerate(videoId, clipIndex, new RegenerateFieldRequest(field, platform), version);
        return redirect(videoId);
    }

    @PostMapping("/videos/{videoId}/dashboard/approve")
    public String approveVideo(@PathVariable UUID videoId) {
        reviewService.approve(videoId);
        return redirect(videoId);
    }

    @PostMapping("/videos/{videoId}/dashboard/clips/{clipIndex}/designed")
    public String renderDesigned(@PathVariable UUID videoId, @PathVariable int clipIndex) {
        designedEditService.render(videoId, clipIndex);
        return redirect(videoId);
    }

    @PostMapping("/videos/{videoId}/dashboard/clips/{clipIndex}/designed/render")
    public String reRenderDesigned(@PathVariable UUID videoId, @PathVariable int clipIndex) {
        designedEditService.forceRender(videoId, clipIndex);
        return redirect(videoId);
    }

    private String redirect(UUID videoId) {
        return "redirect:/videos/" + videoId + "/dashboard";
    }

    private static final List<PipelineStatus> PIPELINE = List.of(
            PipelineStatus.DOWNLOADING, PipelineStatus.MEDIA_PREPARATION, PipelineStatus.FEATURE_EXTRACTION,
            PipelineStatus.CANDIDATE_GENERATION, PipelineStatus.AI_ANALYSIS, PipelineStatus.CLIP_RENDERING,
            PipelineStatus.CONTENT_GENERATION, PipelineStatus.EDIT_PLANNING);

    private List<PipelineStep> pipelineSteps(PipelineStatus current) {
        List<PipelineStep> steps = new ArrayList<>();
        for (PipelineStatus status : PIPELINE) {
            String state = status.ordinal() < current.ordinal() ? "done"
                    : status.ordinal() == current.ordinal() ? "active" : "todo";
            steps.add(new PipelineStep(label(status), state));
        }
        return steps;
    }

    private String label(PipelineStatus status) {
        return switch (status) {
            case DOWNLOADING -> "Download";
            case MEDIA_PREPARATION -> "Media preparation";
            case FEATURE_EXTRACTION -> "Feature extraction";
            case CANDIDATE_GENERATION -> "Candidate generation";
            case AI_ANALYSIS -> "Scoring candidates";
            case CLIP_RENDERING -> "Rendering clips";
            case CONTENT_GENERATION -> "Content generation";
            case EDIT_PLANNING -> "Edit planning";
            case READY_FOR_REVIEW -> "Ready for review";
            default -> status.name();
        };
    }

    private EditClipContentRequest toRequest(ClipEditForm form) {
        List<PlatformEditForm> platformForms = form.getPlatforms() == null ? List.of() : form.getPlatforms();
        List<PlatformVariant> platforms = platformForms.stream().map(this::toVariant).toList();
        return new EditClipContentRequest(form.getVersion(), form.getSummary(), splitCsv(form.getKeywords()),
                splitCsv(form.getTags()), platforms);
    }

    private PlatformVariant toVariant(PlatformEditForm form) {
        String platform = form.getPlatform();
        return switch (form.getShape() == null ? "" : form.getShape().toLowerCase()) {
            case "x" -> new XVariant(platform, form.getTweet(), form.getThreadSuggestion(),
                    splitCsv(form.getHashtags()));
            case "youtube" -> new YouTubeVariant(platform, form.getTitle(), form.getDescription(),
                    splitCsv(form.getSeoTags()));
            case "linkedin" -> new LinkedInVariant(platform, form.getPost(), form.getCarouselHook(),
                    splitCsv(form.getHashtags()), form.getCallToAction());
            case "tiktok" -> new TikTokVariant(platform, form.getCaption(), form.getHookText(),
                    splitCsv(form.getHashtags()));
            default -> new TikTokVariant(platform, form.getCaption(), form.getHookText(), splitCsv(form.getHashtags()));
        };
    }

    private List<String> splitCsv(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(",")).map(String::trim).filter(item -> !item.isEmpty()).toList();
    }
}
