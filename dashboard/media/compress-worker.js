import { Input, BlobSource, ALL_FORMATS, Output, Mp4OutputFormat, StreamTarget, Conversion, Quality, canEncodeAudio } from 'mediabunny';

self.onmessage = async ({ data: { file, key } }) => {
  let input, conversion, handle, directory;
  function diagnostic(stage, details) { self.postMessage({ diagnostic: stage, details }); }
  try {
    diagnostic('capabilities', { secureContext: self.isSecureContext, videoEncoder: !!self.VideoEncoder, audioEncoder: !!self.AudioEncoder, opfs: !!navigator.storage?.getDirectory });
    if (!self.VideoEncoder || !navigator.storage?.getDirectory) throw Error('Use a current browser over trusted HTTPS for local compression.');
    directory = await (await navigator.storage.getDirectory()).getDirectoryHandle('video-uploads', { create: true });
    input = new Input({ source: new BlobSource(file), formats: ALL_FORMATS });
    const video = await input.getPrimaryVideoTrack();
    if (!video) throw Error('No supported video track found.');
    const audioTracks = await input.getAudioTracks();
    const audioInfo = [];
    for (const track of audioTracks) {
      audioInfo.push({ track, codec: await track.getCodec(), codecString: await track.getCodecParameterString(), channels: await track.getNumberOfChannels() });
    }
    diagnostic('audio-tracks', { tracks: audioInfo.map(({ track, codec, codecString, channels }) => ({ number: track.number, codec, codecString, channels })) });
    // Camera recordings can contain unsupported spatial audio alongside playable AAC.
    // Copy a frame-compatible AAC-LC track without requiring an audio decoder/encoder.
    let selectedAudio = audioInfo.find(info => info.codec === 'aac' && info.codecString === 'mp4a.40.2' && info.channels <= 2);
    let transcodeAudio = false;
    if (!selectedAudio && audioTracks.length) {
      const canEncode = await canEncodeAudio('aac', { numberOfChannels: 2, sampleRate: 48000 });
      if (canEncode) {
        for (const info of audioInfo) {
          if (await info.track.canDecode()) { selectedAudio = info; transcodeAudio = true; break; }
        }
      }
      if (!selectedAudio) throw Error('No compatible audio track is available. This browser cannot convert the source audio to stereo AAC. Download the upload log for details.');
    }
    diagnostic('audio-selection', { track: selectedAudio?.track.number, mode: selectedAudio ? (transcodeAudio ? 'transcode' : 'copy-aac') : 'no-source-audio', skippedTracks: audioTracks.length - (selectedAudio ? 1 : 0) });
    const color = await video.getColorSpace();
    diagnostic('input', { codec: await video.getCodec(), width: video.displayWidth, height: video.displayHeight, color });
    if (['pq', 'hlg', 'smpte2084', 'arib-std-b67'].includes(color.transfer)) throw Error('HDR conversion requires validated tone mapping. Export an SDR copy for this release.');
    const scale = Math.min(1, 1280 / video.displayWidth, 800 / video.displayHeight);
    const width = Math.max(8, Math.ceil(video.displayWidth * scale / 8) * 8);
    const height = Math.max(8, Math.ceil(video.displayHeight * scale / 8) * 8);
    const metrics = await video.computeFrameRateMetrics();
    const sourceRate = metrics.medianFrameRate || 30;
    const rate = sourceRate <= 30 ? sourceRate : (Math.abs(sourceRate / 25 - Math.round(sourceRate / 25)) < .0001 ? 25 : (Math.abs(sourceRate / (30000/1001) - Math.round(sourceRate / (30000/1001))) < .0001 ? 30000/1001 : 30));
    const duration = await input.computeDuration();
    const estimate = await navigator.storage.estimate();
    if ((estimate.quota - estimate.usage) < duration * 400000 + 32 * 1024 ** 2) throw Error('Insufficient browser storage for the compressed video.');
    diagnostic('output-plan', { width, height, frameRate: rate, duration, bitrate: 3000000, availableStorage: estimate.quota - estimate.usage });
    const targetFile = await directory.getFileHandle(key + '.mp4', { create: true });
    handle = await targetFile.createSyncAccessHandle();
    handle.truncate(0);
    const output = new Output({ format: new Mp4OutputFormat({ fastStart: false }), target: new StreamTarget(new WritableStream({
      write({ data, position }) {
        let written = 0;
        while (written < data.length) {
          const count = handle.write(data.subarray(written), { at: position + written });
          if (!count) throw Error('Browser storage write failed.');
          written += count;
        }
      }
    })) });
    conversion = await Conversion.init({ input, output,
      video: track => track !== video ? { discard: true } : { codec: 'avc', width, height, fit: 'contain', frameRate: rate, quality: new Quality({ bitrate: 3000000 }), hardwareAcceleration: 'no-preference', allowTransformationMetadata: false },
      audio: track => track !== selectedAudio?.track ? { discard: true } : transcodeAudio ? { codec: 'aac', numberOfChannels: 2, sampleRate: 48000, quality: new Quality({ bitrate: 128000 }), forceTranscode: true } : { codec: 'aac' }
    });
    diagnostic('track-conversion', { discarded: conversion.discardedTracks.map(({ track, reason }) => ({ number: track.number, type: track.type, reason })) });
    if (!conversion.isValid || !conversion.utilizedTracks.includes(video)) throw Error('The browser cannot decode this video or encode the frame-compatible H.264 output. Download the upload log for codec details.');
    if (selectedAudio && !conversion.utilizedTracks.includes(selectedAudio.track)) throw Error('The selected audio track could not be preserved. Download the upload log for the exact codec failure.');
    let lastBucket = -1;
    conversion.onProgress = progress => {
      const bucket = Math.floor(progress * 10);
      if (bucket !== lastBucket) { diagnostic('progress', { percent: Math.round(progress * 100) }); lastBucket = bucket; }
      self.postMessage({ progress });
    };
    await conversion.execute();
    handle.flush(); handle.close(); handle = null;
    self.postMessage({ result: { blob: await targetFile.getFile(), ext: '.mp4', w: width, h: height, o: width >= height ? 'l' : 'p', key } });
  } catch (error) {
    if (conversion && conversion.state !== 'done') await conversion.cancel().catch(() => {});
    self.postMessage({ error: error.message });
  } finally {
    handle?.close(); input?.dispose();
    if (directory && (!conversion || conversion.state !== 'done')) {
      await directory.removeEntry(key + '.mp4').catch(() => {});
    }
  }
};
