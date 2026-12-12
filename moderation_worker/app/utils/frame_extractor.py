import os
import shutil
import tempfile
from typing import List

from utils.ffmpeg_utils import extract_frames


class FrameExtractor:
    def __init__(self, fps: int = 1):
        self.fps = fps

    def extract_frames(self, video_path: str) -> List[str]:
        """
        Extract frames from video using ffmpeg.
        """
        temp_dir = tempfile.mkdtemp()

        extract_frames(video_path, temp_dir, fps=self.fps)

        frames = sorted(
            os.path.join(temp_dir, f)
            for f in os.listdir(temp_dir)
        )

        # Don't leak the temp directory when ffmpeg produced nothing.
        if not frames:
            shutil.rmtree(temp_dir, ignore_errors=True)

        return frames
