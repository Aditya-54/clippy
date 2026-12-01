package com.aditya.clipstream.media;

/** An external media tool (FFmpeg/ffprobe) failed or timed out. */
public class MediaException extends RuntimeException {

    public MediaException(String message) {
        super(message);
    }
}
