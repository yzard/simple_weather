FROM python:3.12-alpine@sha256:cacea6413405af7efdaae645a67f890109dc8a3b5f138162491a2e56e87306a8
WORKDIR /srv
COPY src/relay/server.py src/relay/public.py ./src/relay/
USER 65534:65534
EXPOSE 8787
HEALTHCHECK --interval=30s --timeout=4s --start-period=8s --retries=3 CMD ["python","-B","-c","import urllib.request; urllib.request.urlopen('http://127.0.0.1:8787/weather/health',timeout=3).close()"]
CMD ["python","-B","-m","src.relay.public"]
