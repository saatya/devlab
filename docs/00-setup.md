# Lab 0: Setup

Goal: every tool installed, every tool verified. Don't skip the verify commands; half of all "my code doesn't work" problems are really "my tool isn't what I think it is".

## Hardware

- 16 GB RAM recommended (the full Kubernetes lab runs Jenkins, Prometheus, Grafana, 2 Postgres, a JVM and a Python app).
- Give Docker Desktop / Rancher Desktop **at least 8 GB, ideally 12 GB** of memory and 4 CPUs (Settings → Resources).
- Windows: do everything inside **WSL2 Ubuntu**. Clone the repo inside the Linux filesystem (`~/code`), not under `/mnt/c` (much faster).

## Install

| Tool | Why | Install (macOS with Homebrew; Linux/WSL use your package manager or the linked docs) |
|------|-----|---|
| Git | version control | `brew install git` |
| GitHub CLI | PRs from the terminal | `brew install gh` then `gh auth login` |
| JDK 21 (Temurin) | Java compiler + runtime | `brew install --cask temurin@21` |
| Maven 3.9+ | Java build | `brew install maven` |
| Python 3.13 | Python runtime | `brew install python@3.13` |
| Docker Desktop or Rancher Desktop | containers | docker.com / rancherdesktop.io |
| kind | Kubernetes-in-Docker | `brew install kind` |
| kubectl | Kubernetes CLI | `brew install kubectl` |
| Helm | Kubernetes package manager | `brew install helm` |
| psql | PostgreSQL client | `brew install libpq && brew link --force libpq` |
| IDE | IntelliJ IDEA Community (Java) + VS Code (Python, YAML) | jetbrains.com, code.visualstudio.com |

VS Code extensions: Python, Pylance, Ruff, YAML (Red Hat), Kubernetes, GitLens.

## Verify (paste the outputs into your notes)

```bash
git --version            # 2.40+
gh auth status           # Logged in to github.com
java -version            # openjdk 21...
mvn -v                   # Maven 3.9.x, Java version: 21
python3.13 --version     # 3.13.x
docker info | head -5    # Server running
kind version
kubectl version --client
helm version
psql --version
```

## Get the code into YOUR GitHub

```bash
mkdir -p ~/code && cd ~/code
unzip ~/Downloads/devlab.zip   # or wherever you saved it
cd devlab
git init -b main
git add . && git commit -m "chore: initial import of devlab"
gh repo create devlab --private --source=. --push
```

A private repo is fine for everything except Lab 10, where Jenkins needs to read it. Lab 10 shows both options (public repo, or a GitHub App for a private one).

## First run: prove the toolchain works

```bash
# Java lessons: no build tool needed for single files
cd java-core && java Lesson01Basics.java && cd ..

# Python: one virtual environment per project (never install into the system Python)
cd python-core
python3.13 -m venv .venv && source .venv/bin/activate
pip install pandas==3.1.2 pydantic==2.14.4 pydantic-settings==2.16.4
python lesson01_basics_and_data_structures.py
deactivate && cd ..
```

Both should end with `ALL CHECKS PASSED`.

**Explain it out loud:** What is a virtual environment and why does every Python project get its own? (Answer: isolated dependency set per project, so project A's pandas 3 never breaks project B's pandas 2.)
