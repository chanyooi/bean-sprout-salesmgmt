(() => {
    'use strict';
    const button = document.getElementById('statementImages');
    if (!button) return;
    const status = document.getElementById('statementImageStatus');

    function draw(canvas, {name, rows, merges, breakdown}) {
        const header = rows.findIndex(r => r[0]?.replace(/\s/g, '') === '날짜');
        if (header < 0) throw new Error(name + ' 명세서의 날짜 행을 확인해 주세요.');
        const x = [48];
        for (let i = 0; i < 12; i++) x.push(x[i] + (i === 11 ? 212 : 150));
        const y = [36];
        rows.forEach((_, i) => y.push(y[i] + (i === rows.length - 1 ? 84 :
            i < 2 ? 48 : i < 4 ? 65 : i < header ? 39 : 42)));
        const width = x[12] - x[0];
        canvas.width = x[12] + 48;
        canvas.height = y.at(-1) + 36 + (breakdown.length ? 80 : 0);
        const ctx = canvas.getContext('2d', {alpha: false});
        ctx.fillStyle = 'white';
        ctx.fillRect(0, 0, canvas.width, canvas.height);
        ctx.strokeStyle = '#202020';
        ctx.textBaseline = 'middle';
        function box(left, top, w, h, text, title = false, emphasis = false) {
            if (!title) {
                ctx.lineWidth = emphasis ? 4 : 2;
                ctx.strokeRect(left, top, w, h);
            }
            if (!text) return;
            ctx.fillStyle = text === '확인 필요' ? '#aa2700' : '#111';
            ctx.textAlign = title ? 'left' : 'center';
            const size = Math.min(h * 0.82, title ? 69 : emphasis ? 63 : h <= 51 ? 31 : 40);
            ctx.font = '400 ' + size + 'px "나눔스퀘어 네오 Regular", "NanumSquare Neo Regular", "NanumSquare Neo", "NanumSquareNeo", "Malgun Gothic", "Apple SD Gothic Neo", sans-serif';
            ctx.fillText(text, left + (title ? 6 : w / 2), top + h / 2, w - 14);
        }

        const cells = rows.map(() => Array(12));
        for (const [r, c, endRow, endCol] of merges) {
            for (let i = r; i <= endRow; i++) cells[i].fill(null, c, endCol + 1);
            cells[r][c] = [endRow, endCol];
        }
        rows.forEach((row, r) => {
            for (let c = 0; c < 12; c++) {
                if (cells[r][c] === null) continue;
                const [lastRow, lastCol] = cells[r][c] || [r, c];
                const title = r === 0 && c === 0;
                const label = row[c] || (title ? name : '');
                const emphasis = label.replace(/\s/g, '') === '최종청구금액'
                    || rows[r - 2]?.[c]?.replace(/\s/g, '') === '최종청구금액';
                box(x[c], y[r], x[lastCol + 1] - x[c], y[lastRow + 1] - y[r], label, title, emphasis);
            }
        });
        breakdown.forEach((s, i) => box(x[0] + i * width / 3, y.at(-1), width / 3, 80, s));
        return new Promise((resolve, reject) => canvas.toBlob(blob => {
            if (blob?.type === 'image/jpeg') resolve(blob);
            else reject(new Error(name + ' JPEG 변환에 실패했습니다.'));
        }, 'image/jpeg', 0.95));
    }

    // JPEG is already compressed. Store each file directly in a UTF-8 ZIP.
    const table = Uint32Array.from({length: 256}, (_, n) => {
        for (let i = 0; i < 8; i++) n = (n >>> 1) ^ ((n & 1) ? 0xedb88320 : 0);
        return n;
    });

    function archive() {
        const parts = [], directory = [];
        let offset = 0, directorySize = 0;
        const now = new Date();
        const date = ((now.getFullYear() - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate();
        const time = (now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1);
        return {
            async add(filename, blob) {
                const name = new TextEncoder().encode(filename);
                let crc = -1;
                for (const b of new Uint8Array(await blob.arrayBuffer())) crc = table[(crc ^ b) & 255] ^ (crc >>> 8);
                const local = new DataView(new ArrayBuffer(30));
                local.setUint32(0, 0x04034b50, true);
                local.setUint16(4, 20, true);
                local.setUint16(6, 0x800, true);
                local.setUint16(10, time, true);
                local.setUint16(12, date, true);
                local.setUint32(14, ~crc, true);
                local.setUint32(18, blob.size, true);
                local.setUint32(22, blob.size, true);
                local.setUint16(26, name.length, true);
                const central = new DataView(new ArrayBuffer(46));
                central.setUint32(0, 0x02014b50, true);
                central.setUint16(4, 20, true);
                new Uint8Array(central.buffer, 6, 26).set(new Uint8Array(local.buffer, 4));
                central.setUint32(42, offset, true);
                parts.push(local, name, blob);
                directory.push(central, name);
                offset += 30 + name.length + blob.size;
                directorySize += 46 + name.length;
            },
            finish() {
                const end = new DataView(new ArrayBuffer(22));
                end.setUint32(0, 0x06054b50, true);
                end.setUint16(8, directory.length / 2, true);
                end.setUint16(10, directory.length / 2, true);
                end.setUint32(12, directorySize, true);
                end.setUint32(16, offset, true);
                return new Blob([...parts, ...directory, end], {type: 'application/zip'});
            }
        };
    }

    button.addEventListener('click', async () => {
        if (!button.form.reportValidity()) return;
        const form = new FormData(button.form);
        const month = form.get('month');
        button.disabled = true;
        status.textContent = '전체 명세서를 준비하고 있습니다…';
        try {
            const response = await fetch(button.dataset.url, {method: 'POST', body: new URLSearchParams(form)});
            if (response.status === 400 && response.headers.get('content-type')?.startsWith('text/plain')) {
                throw new Error(await response.text());
            }
            if (!response.ok || !response.headers.get('content-type')?.includes('application/json')) {
                throw new Error('로그인 상태와 명세서 양식을 확인한 뒤 다시 시도해 주세요.');
            }
            const pages = await response.json();
            if (!pages.length) throw new Error('해당 월에 저장할 명세서가 없습니다.');
            const canvas = document.createElement('canvas');
            const zip = archive();
            const warnings = [];
            for (const [i, page] of pages.entries()) {
                status.textContent = '이미지 생성 중 ' + (i + 1) + ' / ' + pages.length;
                const rank = String(i + 1).padStart(3, '0');
                const safe = page.name.replace(/[\\/:*?"<>|\x00-\x1f]/g, '_');
                if (page.rows.some(row => row.includes('확인 필요'))) warnings.push(page.name);
                await zip.add(rank + '_' + safe + '_' + month + '.jpg', await draw(canvas, page));
            }
            canvas.width = 1;
            const link = document.createElement('a');
            link.href = URL.createObjectURL(zip.finish());
            link.download = '송천_' + month + '_거래처별명세서.zip';
            document.body.append(link);
            link.click();
            link.remove();
            setTimeout(() => URL.revokeObjectURL(link.href), 60000);
            status.textContent = month + ' 명세서 ' + pages.length + '장 다운로드 시작'
                + (warnings.length ? ' · 발송 전 수식 확인 필요 — ' + warnings.join(', ') : '');
        } catch (error) {
            status.textContent = '다운로드 실패 · ' + error.message;
        } finally {
            button.disabled = false;
        }
    });
})();
