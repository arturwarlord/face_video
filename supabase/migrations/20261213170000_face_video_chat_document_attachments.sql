-- Allow ordinary document/file attachments in the existing private chat bucket.
-- Existing image, voice, and video message invariants remain unchanged.

alter table public.face_video_messages
    drop constraint if exists face_video_messages_attachment_metadata_check;

alter table public.face_video_messages
    add constraint face_video_messages_attachment_metadata_check
    check (
        (
            attachment_path is null
            and attachment_mime_type is null
            and attachment_file_name is null
            and attachment_size is null
            and attachment_duration_ms is null
            and attachment_waveform is null
        )
        or
        (
            attachment_path is not null
            and attachment_mime_type is not null
            and attachment_file_name is not null
            and char_length(attachment_file_name) between 1 and 255
            and attachment_size is not null
            and attachment_size between 1 and 10485760
            and attachment_path like chat_id::text || '/' || sender_id::text || '/%'
            and (
                (
                    attachment_mime_type = 'image/jpeg'
                    and attachment_duration_ms is null
                    and attachment_waveform is null
                )
                or
                (
                    attachment_mime_type = 'audio/mp4'
                    and attachment_duration_ms is not null
                    and attachment_duration_ms between 1000 and 600000
                    and (
                        attachment_waveform is null
                        or (
                            jsonb_typeof(attachment_waveform) = 'array'
                            and jsonb_array_length(attachment_waveform) between 16 and 96
                        )
                    )
                )
                or
                (
                    attachment_mime_type = 'video/mp4'
                    and attachment_duration_ms is not null
                    and attachment_duration_ms between 1000 and 60000
                    and attachment_waveform is null
                )
                or
                (
                    attachment_mime_type in (
                        'application/pdf',
                        'text/plain',
                        'text/csv',
                        'application/zip',
                        'application/msword',
                        'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
                        'application/vnd.ms-excel',
                        'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
                        'application/vnd.ms-powerpoint',
                        'application/vnd.openxmlformats-officedocument.presentationml.presentation',
                        'application/vnd.oasis.opendocument.text',
                        'application/vnd.oasis.opendocument.spreadsheet',
                        'application/vnd.oasis.opendocument.presentation',
                        'application/rtf',
                        'text/markdown',
                        'application/json',
                        'application/xml',
                        'application/octet-stream'
                    )
                    and attachment_duration_ms is null
                    and attachment_waveform is null
                )
            )
        )
    );

update storage.buckets
set
    public = false,
    file_size_limit = 10485760,
    allowed_mime_types = array[
        'image/jpeg',
        'audio/mp4',
        'video/mp4',
        'application/pdf',
        'text/plain',
        'text/csv',
        'application/zip',
        'application/msword',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'application/vnd.ms-excel',
        'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
        'application/vnd.ms-powerpoint',
        'application/vnd.openxmlformats-officedocument.presentationml.presentation',
        'application/vnd.oasis.opendocument.text',
        'application/vnd.oasis.opendocument.spreadsheet',
        'application/vnd.oasis.opendocument.presentation',
        'application/rtf',
        'text/markdown',
        'application/json',
        'application/xml',
        'application/octet-stream'
    ]::text[]
where id = 'chat-attachments';
