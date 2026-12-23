FROM python:3.12-slim
WORKDIR /app
COPY collector.py dashboard.html ./
ENV DASHBOARD_HOST=0.0.0.0 DASHBOARD_PORT=8787
EXPOSE 8787
CMD ["python", "collector.py"]
