const get = id => document.getElementById(id)
const tabs = [...document.querySelectorAll('.tabs button')]
function choose(i) {
  tabs.forEach((button, n) => button.setAttribute('aria-pressed', String(n === i)))
  get('prepare').textContent = [
    '安装并启动 Docker Desktop，选择 Linux 容器，等到引擎运行后再继续。',
    '安装适合 Mac 芯片的 Docker Desktop 并启动。启动脚本还需要 OpenSSL。',
    '安装 Docker Engine、Compose v2 插件和 OpenSSL。确认当前用户可运行 docker info。'
  ][i]
  get('docker').href = i === 2 ? 'https://docs.docker.com/engine/install/' : 'https://www.docker.com/products/docker-desktop/'
  get('docker').textContent = i === 2 ? '查看 Docker 安装说明 ↗' : '获取 Docker Desktop ↗'
  get('run').textContent = i ? '完整解压 ZIP，在含有 compose.yaml 的目录打开终端，运行下方命令。' : '完整解压 ZIP，打开含有 compose.yaml 的文件夹，双击下方文件。'
  get('cmd').textContent = i ? 'sh start.sh' : 'start.cmd'
  get('copy').hidden = !i
}
tabs.forEach((tab, i) => tab.onclick = () => choose(i))
choose(/Mac/.test(navigator.platform) ? 1 : /Linux/.test(navigator.platform) && !/Android/.test(navigator.userAgent) ? 2 : 0)
get('copy').onclick = async () => {
  try {
    await navigator.clipboard.writeText(get('cmd').textContent)
    get('copy').textContent = '已复制'
  } catch {
    const selection = window.getSelection()
    selection.selectAllChildren(get('cmd'))
    get('copy').textContent = '请手动复制'
  }
  setTimeout(() => get('copy').textContent = '复制', 2000)
}
