const path = require('path');
require('dotenv').config({ path: path.resolve(__dirname, '../.env') });

const NodeMediaServer = require('node-media-server');
const express = require('express');
const { v4: uuidv4 } = require('uuid');
const amqplib = require('amqplib');
const { default: axios } = require('axios');
const { initKafkaConsumer } = require('./kafkaClient');
const Secrets = require('./secrets');
const logger = require('./logger'); // Winston

const config = {
    logType: 3,
    rtmp: { port: 1935 },
    http: { port: 8000, mediaroot: './media', allow_origin: '*' },
};

const nms = new NodeMediaServer(config);

const mediaIdToSessionId = new Map();
const streamWorkerMap = new Map();
const blockedMediaIds = new Set();
const activeStreams = new Map();
const workerHeartbeats = new Map();
const deadWorkers = new Set();

let rabbitChannel = null;

const registryApp = express();
registryApp.use(express.json());

/* ------------------- REGISTRY ------------------- */

registryApp.post('/register', (req, res) => {
    const workerId = uuidv4();
    workerHeartbeats.set(workerId, Date.now());

    logger.info('Worker registered', { workerId });

    res.json({ workerId });
});

registryApp.post('/heartbeat', (req, res) => {
    const { workerId } = req.body;

    if (!workerId) {
        logger.warn('Heartbeat missing workerId');
        return res.status(400).json({ error: 'Missing workerId' });
    }

    if (deadWorkers.has(workerId)) {
        logger.warn('Dead worker heartbeat rejected', { workerId });
        return res.status(403).json({ error: 'WORKER_REVOKED' });
    }

    workerHeartbeats.set(workerId, Date.now());
    logger.debug('Heartbeat received', { workerId });

    res.json({ success: true });
});

registryApp.post('/notify', (req, res) => {
    const { workerId, streamKey } = req.body;

    if (!workerId || !streamKey) {
        logger.warn('Notify missing params', { workerId, streamKey });
        return res.status(400).json({ error: 'Missing workerId or streamKey' });
    }

    if (deadWorkers.has(workerId)) {
        logger.warn('Dead worker notify rejected', { workerId });
        return res.status(403).json({ error: 'WORKER_REVOKED' });
    }

    streamWorkerMap.set(streamKey, workerId);

    logger.info('Stream assigned to worker', { workerId, streamKey });

    res.json({ success: true });
});

/* ------------------- RABBITMQ ------------------- */

async function setupRabbitMQ() {
    const url = `amqp://${Secrets.RABBITMQ_USER}:${Secrets.RABBITMQ_PASS}@${Secrets.RABBITMQ_HOST}:${Secrets.RABBITMQ_PORT}`;
    console.log(url);

    let attempt = 0;
    let delay = 2000;

    while (true) {
        try {
            attempt++;
            logger.info('Connecting to RabbitMQ', { attempt });

            const connection = await amqplib.connect(url);

            connection.on('error', err =>
                logger.error('RabbitMQ connection error', { error: err.message })
            );

            connection.on('close', () => {
                logger.warn('RabbitMQ connection closed');
                rabbitChannel = null;
            });

            const channel = await connection.createChannel();

            channel.on('error', err =>
                logger.error('RabbitMQ channel error', { error: err.message })
            );

            channel.on('close', () => {
                logger.warn('RabbitMQ channel closed');
                rabbitChannel = null;
            });

            await channel.assertQueue('live_transcoding_jobs', { durable: true });

            rabbitChannel = channel;

            logger.info('RabbitMQ connected and queue ready');

            return;

        } catch (err) {
            logger.error('RabbitMQ connection failed', {
                attempt,
                error: err.message
            });

            await new Promise(res => setTimeout(res, delay));
            delay = Math.min(delay * 2, 30000);
        }
    }
}

/* ------------------- WORKER TRACKER ------------------- */

setInterval(() => {
    const now = Date.now();

    for (const [workerId, lastSeen] of workerHeartbeats.entries()) {
        if (now - lastSeen > 30000) {

            logger.warn('Worker marked dead', { workerId });

            workerHeartbeats.delete(workerId);
            deadWorkers.add(workerId);

            for (const [streamKey, assignedWorker] of streamWorkerMap.entries()) {

                if (assignedWorker === workerId) {
                    streamWorkerMap.delete(streamKey);

                    const jobPayload = activeStreams.get(streamKey);

                    if (jobPayload && rabbitChannel) {
                        try {
                            rabbitChannel.sendToQueue(
                                'live_transcoding_jobs',
                                Buffer.from(JSON.stringify(jobPayload)),
                                { persistent: true }
                            );

                            logger.info('Republished job for dead worker', { streamKey });

                        } catch (err) {
                            logger.error('Failed to republish job', {
                                streamKey,
                                error: err.message
                            });
                        }
                    }
                }
            }
        }
    }
}, 10000);

/* ------------------- SERVER ------------------- */

async function startServer() {
    await setupRabbitMQ();

    nms.run();
    logger.info('NodeMediaServer started');

    const port = process.env.REGISTRY_PORT || 7001;

    registryApp.listen(port, () => {
        logger.info('Registry API started', { port });
    });

    initKafkaConsumer(async (mediaId) => {
        logger.warn('Blocking media', { mediaId });

        blockedMediaIds.add(mediaId);

        const sessionId = mediaIdToSessionId.get(mediaId);

        if (sessionId) {
            const session = nms.getSession(sessionId);
            if (session) {
                logger.warn('Rejecting session due to moderation', { sessionId });
                session.reject();
            }
        }

        streamWorkerMap.delete(mediaId);
        activeStreams.delete(mediaId);
    });

    /* ----------- NMS EVENTS ----------- */

    nms.on('prePublish', (id, StreamPath) => {
        if (!rabbitChannel) {
            logger.error('RabbitMQ not ready, rejecting stream');
            nms.getSession(id)?.reject();
            return;
        }

        const mediaId = StreamPath.split('/')[2];

        if (blockedMediaIds.has(mediaId)) {
            logger.warn('Blocked media rejected', { mediaId });
            nms.getSession(id)?.reject();
        }
    });

    nms.on('postPublish', async (id, StreamPath, args) => {
        const mediaId = StreamPath.split('/')[2];
        const pushKey = args?.pushKey;

        if (!mediaId || !pushKey) {
            logger.error('Missing postPublish params', { StreamPath, args });
            return;
        }

        logger.info('Stream started', { mediaId });

        mediaIdToSessionId.set(mediaId, id);

        try {
            const { data } = await axios.post(
                `${Secrets.LIVE_SERVER_URL}/${mediaId}`,
                { mediaId },
                { headers: { 'X-PUSH-KEY': pushKey } }
            );

            const jobPayload = {
                jobId: mediaId,
                assetId: data.assetId,
                encryptionKey: data.encryptionKey,
                moderation: data.moderationEnabled
            };

            activeStreams.set(mediaId, jobPayload);

            if (rabbitChannel) {
                rabbitChannel.sendToQueue(
                    'live_transcoding_jobs',
                    Buffer.from(JSON.stringify(jobPayload)),
                    { persistent: true }
                );

                logger.info('Job published to RabbitMQ', { mediaId });
            }

        } catch (err) {
            logger.error('Failed to start stream mapping', {
                mediaId,
                error: err.message
            });
        }
    });

    nms.on('donePublish', async (id, StreamPath) => {
        const mediaId = StreamPath.split('/')[2];

        logger.info('Stream ended', { mediaId });

        mediaIdToSessionId.delete(mediaId);
        streamWorkerMap.delete(mediaId);
        activeStreams.delete(mediaId);

        try {
            await axios.put(`${Secrets.LIVE_SERVER_URL}/end/${mediaId}`);
            logger.info('Stream cleanup success', { mediaId });
        } catch (err) {
            logger.error('Stream cleanup failed', {
                mediaId,
                error: err.message
            });
        }
    });
}

startServer();