FROM python:3.12-slim

WORKDIR /app
COPY olivia_bridge.py /app/olivia_bridge.py
COPY web_ui.html /app/web_ui.html
COPY manifest.webmanifest /app/manifest.webmanifest
COPY app-icon.svg /app/app-icon.svg
COPY apple-touch-icon.png /app/apple-touch-icon.png
COPY app-icon-192.png /app/app-icon-192.png
COPY app-icon-512.png /app/app-icon-512.png
COPY service-worker.js /app/service-worker.js
COPY assets /app/assets

ENV OLIVIA_HOST=0.0.0.0
ENV OLIVIA_PORT=10000

EXPOSE 10000
CMD ["python", "olivia_bridge.py"]
