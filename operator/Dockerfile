FROM python:3.13-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY featureflags_operator.py .
RUN useradd --uid 10001 --no-create-home op
USER 10001
CMD ["kopf", "run", "featureflags_operator.py", "--all-namespaces", "--standalone", "--liveness=http://0.0.0.0:8080/healthz"]
