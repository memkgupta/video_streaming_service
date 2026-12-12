import subprocess
from pathlib import Path
import logging

logger = logging.getLogger("transcriber_worker.audio_extractor")


class AudioExtractor:

    @staticmethod
    def extract_audio(video_path: str, temp_dir: str) -> str:
        """
        Extracts audio from a local video file using ffmpeg.
        Saves the audio as mono, 16000 Hz, 16-bit PCM WAV in temp_dir.
        """
        audio_path = Path(temp_dir) / "chunk.wav"
        logger.info(f"Running ffmpeg to extract audio from {video_path} to {audio_path}...")

        subprocess.run(
            [
                "ffmpeg",
                "-y",
                "-i",
                video_path,
                "-vn",
                "-acodec",
                "pcm_s16le",
                "-ar",
                "16000",
                "-ac",
                "1",
                str(audio_path)
            ],
            check=True,
            capture_output=True
        )

        return str(audio_path)
