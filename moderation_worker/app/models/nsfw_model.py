import os
import shutil
from typing import List

from nudenet import NudeDetector

from utils.frame_extractor import FrameExtractor


class NSFWModel:
    # NudeDetector returns 18 classes, but most of them describe ordinary
    # people: *_COVERED, FACE_FEMALE / FACE_MALE, BELLY_*, FEET_*, ARMPITS_*.
    # Only *explicit* labels may raise the NSFW score. Including the safe
    # labels made any frame containing a face score ~0.9 and get rejected.
    NSFW_LABELS = {
        "FEMALE_GENITALIA_EXPOSED",
        "MALE_GENITALIA_EXPOSED",
        "ANUS_EXPOSED",
        "FEMALE_BREAST_EXPOSED",
        "BUTTOCKS_EXPOSED",
    }

    def __init__(self, device: str = "cpu", fps: int = 3):
        self.device = device
        self.frame_extractor = FrameExtractor(fps=fps)
        self.detector = NudeDetector()

    def predict(self, video_path: str) -> float:
        frames: List[str] = []

        try:
            frames = self.frame_extractor.extract_frames(video_path)

            if not frames:
                return 0.0

            max_score = 0.0

            for frame in frames:
                detections = self.detector.detect(frame)

                for obj in detections:
                    if obj["class"] not in self.NSFW_LABELS:
                        continue

                    max_score = max(max_score, float(obj["score"]))

                # 🔥 Early exit
                if max_score > 0.95:
                    return max_score

            return max_score

        finally:
            self._cleanup(frames)

    def _cleanup(self, frames: List[str]):
        if not frames:
            return

        temp_dir = os.path.dirname(frames[0])

        if os.path.exists(temp_dir):
            shutil.rmtree(temp_dir, ignore_errors=True)
