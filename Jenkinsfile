// ============================================================================
// CI/CD pipeline (declarative). Lives in git => reviewed in PRs like any code.
//
// Every branch / PR:  lint + unit tests + integration tests + manifest render check
// main only:          build images -> push -> migrate DB -> deploy -> smoke test -> auto-rollback on failure
//
// Credentials used by this pipeline: NONE stored in Jenkins.
//   - Kubernetes: the build pod's ServiceAccount token (short-lived, auto-rotated, RBAC-limited).
//   - Registry: the lab registry needs no auth. In a cloud, use workload identity
//     (EKS Pod Identity/IRSA -> ECR, GKE Workload Identity -> Artifact Registry) instead of passwords.
// ============================================================================
// NOTE on escaping: sh '''...''' is a Groovy string, and Groovy processes backslashes FIRST.
// So a shell line-continuation is written \\ here, and \" becomes \\" . Classic Jenkins gotcha.
pipeline {
  agent {
    kubernetes {
      yamlFile 'jenkins/build-pod.yaml'
      defaultContainer 'tools'
    }
  }

  options {
    timeout(time: 45, unit: 'MINUTES')
    disableConcurrentBuilds()                 // two deploys of the same branch never overlap
    buildDiscarder(logRotator(numToKeepStr: '20'))
  }

  environment {
    REGISTRY_PUSH = 'kind-registry:5000'      // how pods reach the lab registry (Docker network name)
    REGISTRY_PULL = 'localhost:5001'          // how cluster nodes pull from it (containerd mirror)
    NS            = 'orders-dev'
  }

  stages {
    stage('Init') {
      steps {
        script {
          env.TAG = env.GIT_COMMIT.substring(0, 12)   // image tag = commit: traceable + immutable
        }
        sh '''
          apk add --no-cache curl bash >/dev/null
          # Install kubectl the supply-chain-safe way: download AND verify the official checksum.
          KUBECTL_VERSION=$(curl -fsSL https://dl.k8s.io/release/stable.txt)   # LAB: pin a version instead
          curl -fsSLO "https://dl.k8s.io/release/${KUBECTL_VERSION}/bin/linux/amd64/kubectl"
          curl -fsSLO "https://dl.k8s.io/release/${KUBECTL_VERSION}/bin/linux/amd64/kubectl.sha256"
          echo "$(cat kubectl.sha256)  kubectl" | sha256sum -c -
          install -m 0755 kubectl /usr/local/bin/kubectl && rm kubectl kubectl.sha256
          echo "Deploy identity:" && kubectl auth whoami     # prints system:serviceaccount:jenkins:jenkins-deployer
        '''
      }
    }

    stage('Test') {
      parallel {
        stage('inventory-service (Python)') {
          steps {
            container('python') {
              dir('inventory-service') {
                sh '''
                  python -m venv /tmp/venv && . /tmp/venv/bin/activate
                  pip install -q -r requirements-dev.txt
                  ruff check .
                  # postgres sidecar listens on localhost:5432 in this same pod; wait until it accepts connections
                  for i in $(seq 1 30); do
                    python -c "import psycopg; psycopg.connect('postgresql://postgres@localhost:5432/postgres').close()" && break
                    sleep 2
                  done
                  INVENTORY_TEST_PG_URL=postgresql://postgres@localhost:5432/postgres \\
                    pytest --junitxml=reports/junit.xml
                '''
              }
            }
          }
          post { always { junit 'inventory-service/reports/junit.xml' } }
        }

        stage('order-service (Java)') {
          steps {
            container('maven') {
              dir('order-service') {
                // Unit + slice tests and the JaCoCo coverage gate.
                // *IT tests use Testcontainers (need Docker) -> skipped here, run on dev machines.
                sh 'mvn -B -ntp verify -DskipITs'
              }
            }
          }
          post {
            always {
              junit 'order-service/target/surefire-reports/*.xml'
              archiveArtifacts artifacts: 'order-service/target/site/jacoco/**', allowEmptyArchive: true
            }
          }
        }

        stage('operator + manifests') {
          steps {
            container('python') {
              sh '''
                python -m venv /tmp/opvenv && . /tmp/opvenv/bin/activate
                pip install -q -r operator/requirements.txt pytest
                pytest -q operator/tests
              '''
            }
            // Render every manifest: catches YAML/kustomize mistakes before anything is deployed.
            sh 'kubectl kustomize k8s/apps/overlays/dev > /tmp/rendered.yaml && grep -c "^kind:" /tmp/rendered.yaml'
          }
        }
      }
    }

    stage('Build & push images') {
      when { branch 'main' }
      steps {
        container('buildkit') {
          sh '''
            for app in inventory-service order-service; do
              buildctl-daemonless.sh build \\
                --frontend dockerfile.v0 \\
                --local context=$app --local dockerfile=$app \\
                --output type=image,name=$REGISTRY_PUSH/$app:$TAG,push=true,registry.insecure=true
            done
          '''
        }
      }
    }

    stage('Deploy to dev') {
      when { branch 'main' }
      steps {
        sh '''
          set -eu
          # 1. Schema first: run DB migrations as a one-off Job and wait for it.
          sed "s/__TAG__/$TAG/g" k8s/apps/jobs/inventory-migrate.yaml | kubectl apply -f -
          kubectl -n $NS wait --for=condition=complete job/inventory-migrate-$TAG --timeout=180s

          # 2. Pin images to THIS commit with a throwaway overlay on top of overlays/dev.
          mkdir -p k8s/apps/overlays/ci
          printf '%s\\n' \\
            'apiVersion: kustomize.config.k8s.io/v1beta1' \\
            'kind: Kustomization' \\
            'resources: [../dev]' \\
            'images:' \\
            "  - { name: $REGISTRY_PULL/inventory-service, newTag: \\"$TAG\\" }" \\
            "  - { name: $REGISTRY_PULL/order-service, newTag: \\"$TAG\\" }" \\
            > k8s/apps/overlays/ci/kustomization.yaml
          cat k8s/apps/overlays/ci/kustomization.yaml
          kubectl apply -k k8s/apps/overlays/ci

          # 3. Wait for the rolling update to finish (readiness probes must pass).
          kubectl -n $NS rollout status deploy/inventory-service --timeout=300s
          kubectl -n $NS rollout status deploy/order-service --timeout=300s

          # 4. Smoke test from inside the namespace (respects NetworkPolicies).
          sed "s/__TAG__/$TAG/g" k8s/apps/jobs/smoke-test.yaml | kubectl apply -f -
          kubectl -n $NS wait --for=condition=complete job/smoke-test-$TAG --timeout=180s
          kubectl -n $NS logs job/smoke-test-$TAG | tail -n 3
        '''
      }
      post {
        failure {
          sh '''
            echo "Deploy failed: rolling back to the previous ReplicaSets"
            kubectl -n $NS logs job/smoke-test-$TAG --tail=50 || true
            kubectl -n $NS rollout undo deploy/order-service || true
            kubectl -n $NS rollout undo deploy/inventory-service || true
          '''
        }
      }
    }
  }

  post {
    success { echo "Build ${env.TAG} OK" }
    failure { echo "Build ${env.TAG} FAILED: read the first red stage, not the last one" }
  }
}
