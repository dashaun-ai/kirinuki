package ai.dashaun.kirinuki.editor;

import java.util.UUID;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import ai.dashaun.kirinuki.video.VideoService;

@Controller
public class EditorPageController {

    private final VideoService videoService;

    public EditorPageController(VideoService videoService) {
        this.videoService = videoService;
    }

    @GetMapping("/videos/{videoId}/clips/{clipIndex}/editor")
    public String editor(@PathVariable UUID videoId, @PathVariable int clipIndex, Model model) {
        model.addAttribute("video", videoService.findById(videoId));
        model.addAttribute("clipIndex", clipIndex);
        return "editor";
    }
}
