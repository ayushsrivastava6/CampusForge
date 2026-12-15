package com.campusforge.resumes;

import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
class ResumeController {
    private final ResumeParser parser;

    ResumeController(ResumeParser parser) {
        this.parser = parser;
    }

    @PostMapping(path = "/api/v1/me/resume/skills", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    Suggestions suggest(@RequestParam("file") MultipartFile file) {
        return new Suggestions(parser.parse(file));
    }

    record Suggestions(List<String> skills) {}
}
