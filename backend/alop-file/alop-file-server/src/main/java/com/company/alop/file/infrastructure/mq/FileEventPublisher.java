package com.company.alop.file.infrastructure.mq;

import com.company.alop.file.api.event.FileBoundEvent;
import com.company.alop.file.api.event.FileScanCompletedEvent;
import com.company.alop.file.api.event.FileUploadedEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Publishes metadata-only file lifecycle events.
 * By contract, file bytes must never be serialized or published onto MQ channels.
 */
public interface FileEventPublisher {

  void publishUploaded(FileUploadedEvent event);

  void publishScanCompleted(FileScanCompletedEvent event);

  void publishBound(FileBoundEvent event);

  /** Thread-safe in-memory publisher for local verification and unit tests. */
  final class InMemory implements FileEventPublisher {
    private final List<Object> published = new CopyOnWriteArrayList<>();

    @Override
    public void publishUploaded(FileUploadedEvent event) {
      published.add(Objects.requireNonNull(event, "event must not be null"));
    }

    @Override
    public void publishScanCompleted(FileScanCompletedEvent event) {
      published.add(Objects.requireNonNull(event, "event must not be null"));
    }

    @Override
    public void publishBound(FileBoundEvent event) {
      published.add(Objects.requireNonNull(event, "event must not be null"));
    }

    public List<Object> publishedEvents() {
      return List.copyOf(published);
    }
  }
}
