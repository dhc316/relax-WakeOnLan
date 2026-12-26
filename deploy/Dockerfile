FROM python:3.12-slim
ENV WOL_PLATFORM=docker WOL_DATA_DIR=/data PYTHONDONTWRITEBYTECODE=1
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends iproute2 \
    && rm -rf /var/lib/apt/lists/*
COPY server/requirements.txt server/requirements.txt
RUN pip install --no-cache-dir -r server/requirements.txt
COPY server/ server/
COPY web/ web/
EXPOSE 8787
VOLUME ["/data"]
CMD ["python", "-m", "server.main"]
