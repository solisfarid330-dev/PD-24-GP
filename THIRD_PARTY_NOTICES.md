# Third-party notices

## Android LAME wrapper — LGPL-3.0-or-later

PD-24 GP uses `com.github.axet:lame:1.0.9`, the Android JNI wrapper maintained by Alexey Kuznetsov.

- Source: https://gitlab.com/axet/android-lame
- Source release: https://gitlab.com/axet/android-lame/-/tree/lame-1.0.9
- License: GNU Lesser General Public License, version 3.0
- License text: https://www.gnu.org/licenses/lgpl-3.0.html

## LAME native encoder — LGPL-2.1

The wrapper depends on `com.github.axet:liblame:3.100), which packages the LAME native encoder.

- Android packaging source: https://gitlab.com/axet/android-lame
- Upstream LAME project: https://lame.sourceforge.io/
- Source release: https://sourceforge.net/projects/lame/files/lame/3.100/
- License: GNU Lesser General Public License, version 2.1
- License text: https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html

The wrapper and native encoder are separate third-party components and retain their respective LGPL licenses. PD-24 GP does not relicense either component. When distributing builds that include these libraries, retain these notices and provide access to the corresponding source and license texts. The libraries are dynamically linked as Android shared libraries; users may replace compatible LGPL library builds in accordance with the applicable license terms.

PD-24 GP's own application code remains under its own project terms. This notice is informational and is not legal advice.
