FROM python:3.12-slim
LABEL org.opencontainers.image.title="Relax WakeOnLan" \
      org.opencontainers.image.source="https://github.com/dhc316/relax-WakeOnLan" \
      org.opencontainers.image.licenses="CC-BY-NC-SA-4.0"
ENV WOL_PLATFORM=docker WOL_DATA_DIR=/data PYTHONDONTWRITEBYTECODE=1
ENV TZ=Asia/Shanghai
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends iproute2 tzdata \
    && rm -rf /var/lib/apt/lists/*
COPY server/requirements.txt server/requirements.txt
RUN pip install --no-cache-dir -r server/requirements.txt
COPY server/ server/
COPY web/ web/
EXPOSE 8787
VOLUME ["/data"]
HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD ["python", "-c", "import os, urllib.request; urllib.request.urlopen('http://127.0.0.1:' + os.environ.get('WOL_PORT', '8787') + '/api/health', timeout=4).close()"]
CMD ["python", "-m", "server.main"]
