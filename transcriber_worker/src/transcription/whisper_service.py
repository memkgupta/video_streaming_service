from faster_whisper import WhisperModel


class WhisperService:

    def __init__(self):
        self.model = WhisperModel(
            "small",
            device="cpu",
            compute_type="float32"
        )

    def transcribe(self, audio_path: str) -> tuple[list, str]:
        """Return the detected segments and the language Whisper picked."""

        segments, info = self.model.transcribe(
            audio_path,
            word_timestamps=True
        )

        return list(segments), info.language