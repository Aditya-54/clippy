package com.aditya.clipstream.transcription;

import com.aditya.clipstream.config.ClipStreamProperties;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;

/**
 * Talks to the Whisper sidecar (see /transcriber). Speech-to-text runs in Python because
 * faster-whisper is the best-performing local engine; everything else stays in Java.
 */
@Component
public class TranscriptionClient {

    private final RestClient http;

    public TranscriptionClient(ClipStreamProperties props) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(props.pipeline().stageTimeout());
        this.http = RestClient.builder().baseUrl(props.transcriberUrl()).requestFactory(factory).build();
    }

    public Transcript transcribe(Path wav) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new FileSystemResource(wav));
        Transcript transcript = http.post()
                .uri("/transcribe")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(body)
                .retrieve()
                .body(Transcript.class);
        if (transcript == null) throw new IllegalStateException("Transcriber returned an empty response");
        return transcript;
    }
}
