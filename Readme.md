# 🎥 Video Streaming Service

A video streaming backend supporting both **Video on Demand (VOD)** and **Live Streaming**.

This project provides APIs that allow platforms to seamlessly integrate video ingestion, processing, and delivery into their applications.

---

## 🚧 Project Status

This project is currently under active development.  
You may encounter bugs or incomplete edge-case handling.

---

## 🧠 Architecture & Design

In-repository diagrams are available at:

- [docs/architecture.md](docs/architecture.md) for the overall system
- [docs/vod-flow.md](docs/vod-flow.md) for the non-live VOD pipeline
- [docs/live-flow.md](docs/live-flow.md) for the live pipeline from streamer and viewer perspectives
- [plans/to-fix.md](plans/to-fix.md) for the prioritized known issues and fix order

For a detailed breakdown of the system design and architecture, check out this article:

👉 https://mkguptaweb.hashnode.dev/designing-a-video-processing-pipeline

---

## ⚙️ Getting Started

### 1. Clone the repository
```bash
git clone https://github.com/memkgupta/video_streaming_service
cd video_streaming_service
```

## 2. Start services using Docker

```bash
docker-compose up -d --build
```

## 3. Initial Setup
1. Create a User
2. Create an Organization
3. Generate Access Key and Secret
4. Use these credentials to authenticate API requests

### JWT secrets

`user`, `asset-onboarding`, and `api-gateway` use two independent JWT signing keys:

- `JWT_USER_SECRET` — shared by `user` (signs) and `api-gateway` (verifies)
- `JWT_DELIVERY_SECRET` — shared by `asset-onboarding` (signs) and `api-gateway` (verifies)

Generate a fresh value for each (48 bytes, Base64):

```bash
openssl rand -base64 48
```

Set both in `.env` before starting the stack (see `.env.example`). All three services
fail fast at startup if their required secret is missing or invalid. The old key that
was previously committed to this repository is compromised and must never be reused.
Rotating the secrets invalidates all existing user sessions and delivery tokens.

## 🧪 Demo Application
A sample frontend integration (Next.js) is available here:

👉 https://github.com/memkgupta/video_streaming_service_demo_application

## 💡 Features 
1. Live Stream Ingestion
2. Video processing pipeline
3. Chunk-based streaming support
4. Scalable worker architecture
5. API-first design for integrations

## Planned
1. Scaling Live Streaming Ingestion
2. Security in Streaming using AES-128 Encryption
3. Refactor code for deployment
