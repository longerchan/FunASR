#!/usr/bin/env python3
"""
FunASR WebSocket 模拟服务器 — 完全遵循 FunASR 实时协议。
用于验证 Android SDK 客户端的所有功能，无需下载模型。
"""
import asyncio
import json
import ssl
import time
import os
import websockets

HOST = "0.0.0.0"
PORT = 10095

SSL_CERT = os.path.join(os.path.dirname(__file__), "../../ssl_key/server.crt")
SSL_KEY = os.path.join(os.path.dirname(__file__), "../../ssl_key/server.key")

MOCK_TEXTS_ZH = [
    "今天天气真不错",
    "我们下午三点开会讨论项目进展",
    "请大家准时参加",
]

MOCK_TIMESTAMP = [
    [0, 300, "今天"], [300, 600, "天气"], [600, 900, "真不错"]
]

MOCK_SENTENCE_INFO = [
    {"spk": "speaker_1", "start": 0, "end": 5000, "text": "今天天气真不错，我们下午三点开会讨论项目进展。"},
]

PUNC_ARRAY = [{"punc": "。"}, {"punc": "，"}, {"punc": "。"}]


async def handle_client(websocket):
    config = None
    print(f"[connect] client connected")
    try:
        async for message in websocket:
            if isinstance(message, bytes):
                # Audio binary data — just acknowledge receipt
                if config is None:
                    print("[warn] received audio before config, ignoring")
                    continue
                continue

            # Text message — config or control
            try:
                data = json.loads(message)
            except json.JSONDecodeError:
                print(f"[warn] invalid json: {message[:100]}")
                continue

            if "is_speaking" in data and "mode" not in data:
                # Control message: is_speaking toggle
                is_speaking = data.get("is_speaking", True)
                if not is_speaking:
                    # Send 2pass-offline final result
                    text = " ".join(MOCK_TEXTS_ZH)
                    offline_result = {
                        "mode": "2pass-offline",
                        "text": text,
                        "wav_name": config.get("wav_name", "default") if config else "default",
                        "is_final": True,
                        "spk_name": "speaker_1",
                        "spk_score": 0.856,
                        "timestamp": MOCK_TIMESTAMP,
                        "sentence_info": MOCK_SENTENCE_INFO,
                        "punc_array": PUNC_ARRAY,
                    }
                    print(f"[send] 2pass-offline final: {text[:50]}...")
                    await websocket.send(json.dumps(offline_result, ensure_ascii=False))
                continue

            # Initial config message
            config = data
            mode = config.get("mode", "2pass")
            wav_name = config.get("wav_name", "default")
            hotwords = config.get("hotwords", "")
            print(f"[config] mode={mode}, wav_name={wav_name}, hotwords={hotwords}")

            if mode in ("2pass", "online"):
                # Simulate streaming: send partial results
                for i, text in enumerate(MOCK_TEXTS_ZH):
                    await asyncio.sleep(0.8)
                    online_result = {
                        "mode": "2pass-online" if mode == "2pass" else "online",
                        "text": text,
                        "wav_name": wav_name,
                        "is_final": False,
                    }
                    await websocket.send(json.dumps(online_result, ensure_ascii=False))
                    print(f"[send] online #{i}: {text}")
            elif mode == "offline":
                # Wait for audio, then send final
                pass
            else:
                # unknown mode, treat as offline
                pass

    except websockets.exceptions.ConnectionClosedOK:
        print("[disconnect] client closed normally")
    except websockets.exceptions.ConnectionClosedError as e:
        print(f"[disconnect] connection error: {e}")
    except Exception as e:
        print(f"[error] {e}")
    finally:
        print("[disconnect] cleanup")


async def main():
    ssl_context = None
    if os.path.exists(SSL_CERT) and os.path.exists(SSL_KEY):
        ssl_context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ssl_context.load_cert_chain(SSL_CERT, SSL_KEY)
        print(f"[ssl] WSS enabled with {SSL_CERT}")
    else:
        print("[ssl] running without SSL (ws:// only)")

    print(f"[start] FunASR Mock Server listening on {HOST}:{PORT}")
    async with websockets.serve(handle_client, HOST, PORT, ssl=ssl_context):
        await asyncio.Future()  # run forever


if __name__ == "__main__":
    asyncio.run(main())