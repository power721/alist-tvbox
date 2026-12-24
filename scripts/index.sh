# 任何一步失败(下载/解压/写入)都必须非 0 退出:IndexService 依退出码决定是否更新
# index_version,静默吞错会造成版本号与磁盘不一致的假成功
set -e

if [ $# -gt 0 ]; then
  remote=$1

  downloaded=false
  if [ -f "/data/github_proxy.txt" ]; then
    proxy_count=0
    while IFS= read -r proxy || [ -n "$proxy" ]; do
      proxy_count=$((proxy_count + 1))
      [ "$proxy_count" -gt 5 ] && break
      if [ -n "$proxy" ]; then
        case "$proxy" in */) ;; *) proxy="${proxy}/" ;; esac
        candidate="${proxy}https://raw.githubusercontent.com/xiaoyaliu00/data/main/index.zip"
      else
        candidate="https://raw.githubusercontent.com/xiaoyaliu00/data/main/index.zip"
      fi
      if wget -t 1 "${candidate}" -O index.zip 2>/dev/null; then
        downloaded=true
        break
      fi
    done < "/data/github_proxy.txt"
  fi

  # 所有代理失败，尝试直连和备用地址
  if [ "$downloaded" = false ]; then
    wget -t 2 https://raw.githubusercontent.com/xiaoyaliu00/data/main/index.zip -O index.zip || \
    wget -t 2 https://d.har01d.cn/index.zip -O index.zip
  fi

  if [ ! -f index.zip ]; then
    echo "Failed to download index compressed file, the index file upgrade process has aborted"
    exit 1
  else
    unzip -o -q -P abcd index.zip
    cat /index/index.share.txt >> index.video.txt
    sed -i 's/🏷️我的115分享/我的115分享/' /index/index.115.txt
    sed -i 's/🌀我的夸克分享/我的夸克分享/' /index/index.quark.txt
    cat index.video.txt index.comics.txt index.docu.txt index.daily.txt index.movie.txt index.tv.txt | sort -u >index.merged.txt
    cat index.merged.txt index.book.txt index.music.txt index.non.video.txt index.reality.txt | sort -u >/index/index.txt
    mv index*.txt /index/
    echo $(date) "update index successfully, your new version.txt is $remote"
    echo "$remote" >/index/version.txt
    rm -f index.*
  fi
fi
