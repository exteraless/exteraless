package app.exteraless.ai.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class Message {

    private final String role;
    private final String content;
    private ArrayList<ImagePart> images;

    public Message(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public Message(String role, String content, byte[] imageData, String mimeType) {
        this(role, content);
        if (imageData != null && imageData.length > 0) {
            images = new ArrayList<>(Collections.singletonList(new ImagePart(imageData, mimeType)));
        }
    }

    public Message(String role, String content, List<ImagePart> images) {
        this(role, content);
        if (images != null && !images.isEmpty()) {
            this.images = new ArrayList<>(images);
        }
    }

    public String role() {
        return role;
    }

    public String content() {
        return content;
    }

    public List<ImagePart> getImages() {
        return images == null ? Collections.emptyList() : images;
    }

    /** First attached image, kept for callers that only use one image. */
    public byte[] getImageData() {
        ImagePart image = firstImage();
        return image == null ? null : image.getData();
    }

    /** MIME type of the first attached image. */
    public String getMimeType() {
        ImagePart image = firstImage();
        return image == null ? null : image.getMimeType();
    }

    private ImagePart firstImage() {
        if (images == null || images.isEmpty()) {
            return null;
        }
        return images.get(0);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (other == null || Message.class != other.getClass()) {
            return false;
        }
        return Objects.equals(content, ((Message) other).content);
    }

    @Override
    public int hashCode() {
        return Objects.hash(role, content);
    }
}
