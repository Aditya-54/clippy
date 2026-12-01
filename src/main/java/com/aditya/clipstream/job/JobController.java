package com.aditya.clipstream.job;

import com.aditya.clipstream.job.JobDtos.JobDetail;
import com.aditya.clipstream.job.JobDtos.JobView;
import com.aditya.clipstream.job.JobDtos.UploadResult;
import com.aditya.clipstream.realtime.JobStreamRegistry;
import com.aditya.clipstream.security.AuthUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

@RestController
@RequestMapping("/api/jobs")
@Tag(name = "Clipping jobs")
public class JobController {

    private final JobService jobService;
    private final JobStreamRegistry streams;

    public JobController(JobService jobService, JobStreamRegistry streams) {
        this.jobService = jobService;
        this.streams = streams;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload a video and start a clipping job")
    public ResponseEntity<UploadResult> upload(@RequestPart("file") MultipartFile file,
                                               @RequestParam(required = false) Integer clipCount,
                                               @RequestParam(required = false) String title,
                                               @AuthenticationPrincipal AuthUser user) throws IOException {
        UploadResult result = jobService.create(user.id(), file, clipCount, title);
        return ResponseEntity.status(result.deduplicated() ? HttpStatus.OK : HttpStatus.ACCEPTED).body(result);
    }

    @GetMapping
    public List<JobView> list(@AuthenticationPrincipal AuthUser user) {
        return jobService.list(user.id());
    }

    @GetMapping("/{id}")
    public JobDetail get(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        return jobService.get(user.id(), id);
    }

    @GetMapping(path = "/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Live job progress (Server-Sent Events)")
    public SseEmitter stream(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        return streams.subscribe(jobService.currentProgress(user.id(), id));
    }

    @PostMapping("/{id}/cancel")
    public JobView cancel(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        return jobService.cancel(user.id(), id);
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Retry a failed/cancelled job, resuming from its last completed stage")
    public JobView retry(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        return jobService.retry(user.id(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        jobService.delete(user.id(), id);
    }

    /** Spring serves Range requests for Resource bodies automatically, so the browser can seek. */
    @GetMapping("/{id}/clips/{clipId}/file")
    public ResponseEntity<Resource> clipFile(@PathVariable Long id, @PathVariable Long clipId,
                                             @RequestParam(defaultValue = "false") boolean download,
                                             @AuthenticationPrincipal AuthUser user) {
        Path file = jobService.clipFile(user.id(), id, clipId);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok().contentType(MediaType.valueOf("video/mp4"));
        if (download) {
            response.header(HttpHeaders.CONTENT_DISPOSITION,
                    ContentDisposition.attachment().filename("clipstream-" + id + "-" + file.getFileName()).build().toString());
        }
        return response.body(new FileSystemResource(file));
    }
}
