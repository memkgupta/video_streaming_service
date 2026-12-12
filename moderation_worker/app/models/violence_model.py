import logging
import os
import shutil
from typing import List

import torch
import torchvision.transforms as transforms
from PIL import Image
from torchvision import models

from utils.frame_extractor import FrameExtractor

logger = logging.getLogger(__name__)


class ViolenceModel:
    """
    Violence classifier.

    The previous implementation replaced the classification head of an
    ImageNet-pretrained ResNet18 with a *randomly initialised* linear layer and
    then used its sigmoid output as a violence score. That output is noise, so
    clean videos were rejected at random.

    The model is therefore disabled unless trained weights are supplied via
    ``VIOLENCE_MODEL_PATH`` (or ``weights_path``). While disabled `predict`
    returns 0.0 and the model cannot influence moderation decisions.
    """

    def __init__(self, device: str = "cpu", fps: int = 2, weights_path: str | None = None):
        self.device = device
        self.frame_extractor = FrameExtractor(fps=fps)
        self.weights_path = weights_path or os.environ.get("VIOLENCE_MODEL_PATH")
        self.model = self._load_model()

        self.transform = transforms.Compose([
            transforms.Resize((224, 224)),
            transforms.ToTensor(),
        ])

    def _load_model(self):
        if not self.weights_path:
            logger.warning(
                "VIOLENCE_MODEL_PATH not set - violence detection is disabled "
                "(no trained checkpoint available)."
            )
            return None

        if not os.path.exists(self.weights_path):
            logger.error(
                "Violence model checkpoint not found at %s - violence detection is disabled.",
                self.weights_path,
            )
            return None

        model = models.resnet18(weights=None)
        model.fc = torch.nn.Sequential(
            torch.nn.Linear(model.fc.in_features, 1),
            torch.nn.Sigmoid(),
        )

        state_dict = torch.load(
            self.weights_path,
            map_location=self.device,
            weights_only=True,
        )

        # Accept checkpoints saved as {"state_dict": ...} or bare state dicts.
        if isinstance(state_dict, dict) and "state_dict" in state_dict:
            state_dict = state_dict["state_dict"]

        model.load_state_dict(state_dict)
        model.to(self.device)
        model.eval()

        logger.info("Loaded violence checkpoint from %s", self.weights_path)
        return model

    def _predict_frame(self, image_path: str) -> float:
        image = Image.open(image_path).convert("RGB")
        tensor = self.transform(image).unsqueeze(0).to(self.device)

        with torch.no_grad():
            output = self.model(tensor)

        return float(output.item())

    def predict(self, video_path: str) -> float:
        if self.model is None:
            return 0.0

        frames: List[str] = []

        try:
            frames = self.frame_extractor.extract_frames(video_path)

            if not frames:
                return 0.0

            scores = []

            for frame in frames:
                score = self._predict_frame(frame)
                scores.append(score)

                # 🔥 Early exit (violence detected strongly)
                if score > 0.9:
                    return score

            # 🔥 Aggregation strategy
            return max(scores)

        finally:
            self._cleanup(frames)

    def _cleanup(self, frames: List[str]):
        if not frames:
            return

        temp_dir = os.path.dirname(frames[0])

        if os.path.exists(temp_dir):
            shutil.rmtree(temp_dir, ignore_errors=True)
