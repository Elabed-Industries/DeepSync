import React from 'react';
import { View } from 'react-native';
import Markdown from 'react-native-markdown-display';
import { WebView } from 'react-native-webview';

export default function Rich({ content }: { content: string }) {
  const parts = content.split(
    /(\$\$[\s\S]+?\$\$|\\\[[\s\S]+?\\\]|\\\([\s\S]+?\\\)|\$[^\n$]+\$)/g
  );
  return (
    <View>
      {parts.map((p, i) => {
        if (i % 2 === 0) {
          return (
            <Markdown
              key={i}
              style={{
                body: { color: '#f1f5f9' },
                code_inline: { color: '#111' },
                fence: { color: '#111' },
              }}
            >
              {p}
            </Markdown>
          );
        }
        const math = p.replace(
          /^\$\$|\$\$$|^\\\[|\\\]$|^\\\(|\\\)$|^\$|\$$/g,
          ''
        );
        const safe = JSON.stringify(math).replace(/</g, '\\u003c');
        return (
          <WebView
            key={i}
            style={{ height: 90, backgroundColor: 'transparent' }}
            originWhitelist={['*']}
            onShouldStartLoadWithRequest={(r) =>
              r.url === 'about:blank' || r.url.startsWith('data:')
            }
            source={{
              html: `<meta name="viewport" content="width=device-width"><link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/katex@0.16.22/dist/katex.min.css"><div id="m" style="color:white;overflow:auto"></div><script src="https://cdn.jsdelivr.net/npm/katex@0.16.22/dist/katex.min.js"></script><script>const t=${safe};try{katex.render(t,document.getElementById('m'),{throwOnError:false,trust:false})}catch(e){document.getElementById('m').textContent=t}</script>`,
            }}
          />
        );
      })}
    </View>
  );
}
