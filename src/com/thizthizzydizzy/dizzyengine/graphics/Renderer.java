package com.thizthizzydizzy.dizzyengine.graphics;
import static com.thizthizzydizzy.dizzyengine.platform.GL.*;
import com.thizthizzydizzy.dizzyengine.DizzyEngine;
import com.thizthizzydizzy.dizzyengine.MathUtil;
import com.thizthizzydizzy.dizzyengine.ResourceManager;
import com.thizthizzydizzy.dizzyengine.debug.performance.PerformanceTracker;
import com.thizthizzydizzy.dizzyengine.graphics.image.Color;
import com.thizthizzydizzy.dizzyengine.graphics.text.Font;
import com.thizthizzydizzy.dizzyengine.graphics.text.FontCharacter;
import com.thizthizzydizzy.dizzyengine.logging.Logger;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Stack;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
public class Renderer{
    private static Shader defaultShader;
    private static Shader shader;
    private static Font defaultFont;
    private static Font font;
    private static Stack<Bound> boundStack = new Stack<>();
    private static Matrix4fStack modelMatStack = new Matrix4fStack(64);
    protected static final HashMap<String, Element> elements = new HashMap<>();
    public static float preferredTextScale = 24;
    private static final ArrayList<Function<Matrix4f, Matrix4f>> viewPreprocessors = new ArrayList<>();
    public static void addViewMatrixPreprocessor(Function<Matrix4f, Matrix4f> preprocessor){
        viewPreprocessors.add(preprocessor);
    }
    private static final String[] fallbackFontPaths = new String[]{
        "/usr/share/fonts/liberation/LiberationSans-Regular.ttf",
        "/usr/share/fonts/liberation-fonts/LiberationSans-Regular.ttf",
        "C:\\Windows\\Fonts\\comic.ttf"
    };
    public static void setDefaultFont(Font f){
        defaultFont = f;
        if(font==null)font = f;
    }
    public static void setFont(Font f){
        font = f;
    }
    public static Font getFont(){
        Logger.push(Renderer.class);
        if(font==null&&defaultFont==null){
            Logger.warn("defaultFont is null! Attempting to set default font to a fallback font.");
            for(String path : fallbackFontPaths){
                Logger.warn("Attempting to load fallback font: "+path);
                Font fallbackFont = null;
                try{
                    fallbackFont = Font.loadFont(ResourceManager.loadData(new FileInputStream(new File(path))));
                }catch(Exception ex){
                    Logger.warn("Failed to load fallback font: "+path, ex);
                }
                if(fallbackFont!=null){
                    setDefaultFont(fallbackFont);
                    Logger.warn("Set fallback font: "+path);
                    break;
                }
            }
            if(defaultFont==null){
                Logger.error("Unable to set fallback font!");
            }
        }
        if(font==null){
            Logger.warn("font is null! Setting to default font.");
            setFont(defaultFont);
        }
        Logger.pop();
        return font;
    }
    public static void resetFont(){
        font = defaultFont;
    }
    static{
        elements.put("rect", createRectangleElement(0, 0, 1, 1));
        elements.put("rect-xz", createXZRectangleElement(0, 0, 1, 1));
        elements.put("cube", new Element(){
            public int vao, vbo, ebo;
            @Override
            public void init(){
                vao = glGenVertexArrays();
                vbo = glGenBuffers();
                ebo = glGenBuffers();
                float[] verticies = new float[]{
                    //+z
                    0, 0, 1, 0, 0, 1, 0, 1,
                    0, 1, 1, 0, 0, 1, 0, 0,
                    1, 0, 1, 0, 0, 1, 1, 1,
                    1, 1, 1, 0, 0, 1, 1, 0,
                    //-z
                    0, 0, 0, 0, 0, -1, 0, 1,
                    1, 0, 0, 0, 0, -1, 1, 1,
                    0, 1, 0, 0, 0, -1, 0, 0,
                    1, 1, 0, 0, 0, -1, 1, 0,
                    //+y
                    0, 1, 0, 0, 1, 0, 0, 0,
                    1, 1, 0, 0, 1, 0, 1, 0,
                    0, 1, 1, 0, 1, 0, 0, 1,
                    1, 1, 1, 0, 1, 0, 1, 1,
                    //-y
                    0, 0, 0, 0, -1, 0, 0, 1,
                    0, 0, 1, 0, -1, 0, 0, 0,
                    1, 0, 0, 0, -1, 0, 1, 1,
                    1, 0, 1, 0, -1, 0, 1, 0,
                    //+x
                    1, 0, 0, 1, 0, 0, 0, 1,
                    1, 0, 1, 1, 0, 0, 1, 1,
                    1, 1, 0, 1, 0, 0, 0, 0,
                    1, 1, 1, 1, 0, 0, 1, 0,
                    //-x
                    0, 0, 0, -1, 0, 0, 0, 1,
                    0, 1, 0, -1, 0, 0, 0, 0,
                    0, 0, 1, -1, 0, 0, 1, 1,
                    0, 1, 1, -1, 0, 0, 1, 0
                };
                int[] indicies = new int[]{
                    //+z
                    1, 0, 2,
                    3, 1, 2,
                    //-z
                    5, 4, 6,
                    7, 5, 6,
                    //+y
                    9, 8, 10,
                    11, 9, 10,
                    //-y
                    13, 12, 14,
                    15, 13, 14,
                    //+x
                    17, 16, 18,
                    19, 17, 18,
                    //-x
                    21, 20, 22,
                    23, 21, 22
                };

                glBindVertexArray(vao);

                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

                //pos
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

                //norm
                glEnableVertexAttribArray(1);
                glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

                //tex
                glEnableVertexAttribArray(2);
                glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

                glBindVertexArray(0);
            }
            @Override
            public void draw(){
                glBindVertexArray(vao);
                glDrawElements(GL_TRIANGLES, 36, GL_UNSIGNED_INT, 0);
                PerformanceTracker.incrementCounter("glDrawElements");
                glBindVertexArray(0);
            }
            @Override
            public void cleanup(){
                glDeleteBuffers(ebo);
                glDeleteBuffers(vbo);
                glDeleteVertexArrays(vao);
            }
        });
    }
    private static Element createRectangleElement(float left, float top, float right, float bottom){
        return new Element(){
            public int vao, vbo, ebo;
            @Override
            public void init(){
                vao = glGenVertexArrays();
                vbo = glGenBuffers();
                ebo = glGenBuffers();

                float[] verticies = new float[]{
                    0, 0, 0, 0, 0, 1, left, bottom,//top left
                    0, 1, 0, 0, 0, 1, left, top,//bottom left
                    1, 0, 0, 0, 0, 1, right, bottom,//top right
                    1, 1, 0, 0, 0, 1, right, top//bottom right
                };
                int[] indicies = new int[]{
                    1, 0, 2,
                    3, 1, 2
                };

                glBindVertexArray(vao);

                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

                //pos
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

                //norm
                glEnableVertexAttribArray(1);
                glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

                //tex
                glEnableVertexAttribArray(2);
                glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

                glBindVertexArray(0);
            }
            @Override
            public void draw(){
                glBindVertexArray(vao);
                glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);
                PerformanceTracker.incrementCounter("glDrawElements");
                glBindVertexArray(0);
            }
            @Override
            public void cleanup(){
                glDeleteBuffers(ebo);
                glDeleteBuffers(vbo);
                glDeleteVertexArrays(vao);
            }
        };
    }
    private static Element createXZRectangleElement(float left, float top, float right, float bottom){
        return new Element(){
            public int vao, vbo, ebo;
            @Override
            public void init(){
                vao = glGenVertexArrays();
                vbo = glGenBuffers();
                ebo = glGenBuffers();

                float[] verticies = new float[]{
                    0, 0, 0, 0, 1, 0, left, bottom,//top left
                    0, 0, 1, 0, 1, 0, left, top,//bottom left
                    1, 0, 0, 0, 1, 0, right, bottom,//top right
                    1, 0, 1, 0, 1, 0, right, top//bottom right
                };
                int[] indicies = new int[]{
                    1, 0, 2,
                    3, 1, 2
                };

                glBindVertexArray(vao);

                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

                //pos
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

                //norm
                glEnableVertexAttribArray(1);
                glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

                //tex
                glEnableVertexAttribArray(2);
                glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

                glBindVertexArray(0);
            }
            @Override
            public void draw(){
                glBindVertexArray(vao);
                glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);
                PerformanceTracker.incrementCounter("glDrawElements");
                glBindVertexArray(0);
            }
            @Override
            public void cleanup(){
                glDeleteBuffers(ebo);
                glDeleteBuffers(vbo);
                glDeleteVertexArrays(vao);
            }
        };
    }
    private static Element createRegularPolygonElement(int sides){
        return new Element(){
            public int vao, vbo, ebo;
            @Override
            public void init(){
                vao = glGenVertexArrays();
                vbo = glGenBuffers();
                ebo = glGenBuffers();

                ArrayList<Float> verticiesList = new ArrayList<>();
                verticiesList.addAll(Arrays.asList(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f));//center point
                float angle = 0;
                for(int i = 0; i<sides; i++){
                    float x = (float)Math.cos(Math.toRadians(angle-90));
                    float y = (float)Math.sin(Math.toRadians(angle-90));
                    verticiesList.addAll(Arrays.asList(x, y, 0f, 0f, 0f, 1f, 0f, 0f));
                    angle += (360f/sides);
                }

                float[] verticies = new float[verticiesList.size()];
                for(int i = 0; i<verticiesList.size(); i++)
                    verticies[i] = verticiesList.get(i);

                ArrayList<Integer> indiciesList = new ArrayList<>();
                for(int i = 0; i<sides; i++){
                    indiciesList.add(0);
                    indiciesList.add(i+1);
                    indiciesList.add(i+2);
                }
                int[] indicies = new int[indiciesList.size()];
                for(int i = 0; i<indiciesList.size(); i++){
                    indicies[i] = indiciesList.get(i);
                }

                glBindVertexArray(vao);

                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

                //pos
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

                //norm
                glEnableVertexAttribArray(1);
                glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

                //tex
                glEnableVertexAttribArray(2);
                glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

                glBindVertexArray(0);
            }
            @Override
            public void draw(){
                glBindVertexArray(vao);
                glDrawElements(GL_TRIANGLES, sides*3, GL_UNSIGNED_INT, 0);
                PerformanceTracker.incrementCounter("glDrawElements");
                glBindVertexArray(0);
            }
            @Override
            public void cleanup(){
                glDeleteBuffers(ebo);
                glDeleteBuffers(vbo);
                glDeleteVertexArrays(vao);
            }
        };
    }
    private static Element createHollowRegularPolygonElement(int sides, float sizeRatioX, float sizeRatioY){
        return createHollowRegularPolygonSegmentElement(sides, sizeRatioX, sizeRatioY, 0, sides);
    }
    private static Element createHollowRegularPolygonSegmentElement(int sides, float sizeRatioX, float sizeRatioY, int left, int right){
        return new Element(){
            public int vao, vbo, ebo;
            @Override
            public void init(){
                vao = glGenVertexArrays();
                vbo = glGenBuffers();
                ebo = glGenBuffers();

                int actualSides = 0;

                // Hi future thiz, you have found that this does not work. congratz.
                // You need to properly start at one end of the arc and draw to the other, rather than using this "in range" nonsense.
                ArrayList<Float> verticiesList = new ArrayList<>();
                float angle = 0;
                for(int i = 0; i<sides; i++){
                    boolean inRange = false;
                    if(left>right)inRange = i>=left||i<=right;
                    else
                        inRange = i>=left&&i<=right;
                    float x = (float)Math.cos(Math.toRadians(angle-90));
                    float y = (float)Math.sin(Math.toRadians(angle-90));
                    if(inRange){
                        verticiesList.addAll(Arrays.asList(x, y, 0f, 0f, 0f, 1f, 0f, 0f));
                        verticiesList.addAll(Arrays.asList(x*sizeRatioX, y*sizeRatioY, 0f, 0f, 0f, 1f, 0f, 0f));
                        actualSides++;
                    }
                    angle += (360f/sides);
                }

                float[] verticies = new float[verticiesList.size()];
                for(int i = 0; i<verticiesList.size(); i++)
                    verticies[i] = verticiesList.get(i);

                ArrayList<Integer> indiciesList = new ArrayList<>();
                for(int i = 0; i<actualSides; i++){
                    indiciesList.add(0);
                    indiciesList.add(i+1);
                    indiciesList.add(i+2);
                    indiciesList.add(0);
                    indiciesList.add(i+2);
                    indiciesList.add(i+3);
                }
                int[] indicies = new int[indiciesList.size()];
                for(int i = 0; i<indiciesList.size(); i++){
                    indicies[i] = indiciesList.get(i);
                }

                glBindVertexArray(vao);

                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

                //pos
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

                //norm
                glEnableVertexAttribArray(1);
                glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

                //tex
                glEnableVertexAttribArray(2);
                glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

                glBindVertexArray(0);
            }
            @Override
            public void draw(){
                glBindVertexArray(vao);
                glDrawElements(GL_TRIANGLES, sides*6, GL_UNSIGNED_INT, 0);
                PerformanceTracker.incrementCounter("glDrawElements");
                glBindVertexArray(0);
            }
            @Override
            public void cleanup(){
                glDeleteBuffers(ebo);
                glDeleteBuffers(vbo);
                glDeleteVertexArrays(vao);
            }
        };
    }
    private static Element createHollowCosGearElement(int teeth, int resolution, float toothSizeRatio, float sizeRatio){
        return new Element(){
            public int vao, vbo, ebo;
            @Override
            public void init(){
                vao = glGenVertexArrays();
                vbo = glGenBuffers();
                ebo = glGenBuffers();

                ArrayList<Float> verticiesList = new ArrayList<>();
                float angle = 0;
                for(int i = 0; i<teeth*resolution; i++){
                    float toothRad = 1+(float)((toothSizeRatio/2)*Math.cos(Math.toRadians(teeth*angle)));
                    float x = (float)Math.cos(Math.toRadians(angle-90));
                    float y = (float)Math.sin(Math.toRadians(angle-90));
                    verticiesList.addAll(Arrays.asList(x*toothRad, y*toothRad, 0f, 0f, 0f, 1f, 0f, 0f));
                    verticiesList.addAll(Arrays.asList(x*sizeRatio, y*sizeRatio, 0f, 0f, 0f, 1f, 0f, 0f));
                    angle += (360f/(teeth*resolution));
                }

                float[] verticies = new float[verticiesList.size()];
                for(int i = 0; i<verticiesList.size(); i++)
                    verticies[i] = verticiesList.get(i);

                ArrayList<Integer> indiciesList = new ArrayList<>();
                for(int i = 0; i<teeth*resolution; i++){
                    indiciesList.add(0);
                    indiciesList.add(i+1);
                    indiciesList.add(i+2);
                    indiciesList.add(0);
                    indiciesList.add(i+2);
                    indiciesList.add(i+3);
                }
                int[] indicies = new int[indiciesList.size()];
                for(int i = 0; i<indiciesList.size(); i++){
                    indicies[i] = indiciesList.get(i);
                }

                glBindVertexArray(vao);

                glBindBuffer(GL_ARRAY_BUFFER, vbo);
                glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
                glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

                //pos
                glEnableVertexAttribArray(0);
                glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

                //norm
                glEnableVertexAttribArray(1);
                glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

                //tex
                glEnableVertexAttribArray(2);
                glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

                glBindVertexArray(0);
            }
            @Override
            public void draw(){
                glBindVertexArray(vao);
                glDrawElements(GL_TRIANGLES, teeth*resolution*6, GL_UNSIGNED_INT, 0);
                PerformanceTracker.incrementCounter("glDrawElements");
                glBindVertexArray(0);
            }
            @Override
            public void cleanup(){
                glDeleteBuffers(ebo);
                glDeleteBuffers(vbo);
                glDeleteVertexArrays(vao);
            }
        };
    }
    public static void initElements(){
        restoreElements();
        DizzyEngine.addShutdownHook(Renderer::cleanupElements);
    }
    /** Recreate element buffers after context loss without adding cleanup hooks. */
    public static void restoreElements(){
        for(Element e : elements.values())e.init();
    }
    public static void cleanupElements(){
        for(Element e : elements.values())e.cleanup();
    }
    public static void drawHorizontalLine(float x1, float y, float x2, float thickness, int texture){
        fillRect(x1, y-thickness/2, x2, y+thickness/2, texture);
    }
    public static void drawVerticalLine(float x, float y1, float y2, float thickness, int texture){
        fillRect(x-thickness/2, y1, x+thickness/2, y2, texture);
    }
    public static void fillRect(float left, float top, float right, float bottom){
        fillRect(left, top, right, bottom, 0);
    }
    public static void fillRect(float left, float top, float right, float bottom, int texture){
        if(right<left){
            float r = left;
            float l = right;
            right = r;
            left = l;
        }
        if(bottom<top){
            float b = top;
            float t = bottom;
            bottom = b;
            top = t;
        }
        bindTexture(texture);
        drawElement("rect", left, top, right-left, bottom-top);
    }
    public static void fillXYRect(float x1, float y1, float x2, float y2, float z, int texture){
        if(x2<x1){
            float r = x1;
            float l = x2;
            x2 = r;
            x1 = l;
        }
        if(y2<y1){
            float b = y1;
            float t = y2;
            y2 = b;
            y1 = t;
        }
        bindTexture(texture);

        model(new Matrix4f().setTranslation(x1, y1, z).scale(x2-x1, y2-y1, 1));
        drawElement("rect");
        resetModelMatrix();
    }
    public static void fillXZRect(float x1, float z1, float x2, float z2, float y, int texture){
        if(x2<x1){
            float r = x1;
            float l = x2;
            x2 = r;
            x1 = l;
        }
        if(z2<z1){
            float b = z1;
            float t = z2;
            z2 = b;
            z1 = t;
        }
        bindTexture(texture);

        model(new Matrix4f().setTranslation(x1, y, z1).scale(x2-x1, 1, z2-z1));
        drawElement("rect-xz");
        resetModelMatrix();
    }
    // Much faster than using stencil bounds
    public static void fillRectWithBound(float left, float top, float right, float bottom, int texture, float leftBound, float topBound, float rightBound, float bottomBound){
        float width = right-left;
        float height = bottom-top;

        float rectLeft = Math.max(left, leftBound);
        float rectTop = Math.max(top, topBound);
        float rectRight = Math.min(right, rightBound);
        float rectBottom = Math.min(bottom, bottomBound);

        float rectWidth = rectRight-rectLeft;
        float rectHeight = rectBottom-rectTop;
        if(rectWidth<=0||rectHeight<=0)return;//bounded out of existence

        float texLeft = Math.max(0, leftBound-left)/width;
        float texTop = Math.max(0, topBound-top)/height;

        float texRight = 1+Math.min(0, rightBound-right)/width;
        float texBottom = 1+Math.min(0, bottomBound-bottom)/height;

        fillRect(rectLeft, rectTop, rectRight, rectBottom, texture, texLeft, texTop, texRight, texBottom);
    }
    public static void fillRect(float left, float top, float right, float bottom, int texture, float texLeft, float texTop, float texRight, float texBottom){
        if(right<left){
            float r = left;
            float l = right;
            right = r;
            left = l;
        }
        if(bottom<top){
            float b = top;
            float t = bottom;
            bottom = b;
            top = t;
        }
        bindTexture(texture);
        String key = "DizzyEngine:Rectangle_"+texLeft+"_"+texTop+"_"+texRight+"_"+texBottom;
        var element = elements.get(key);
        if(element==null){
            element = createRectangleElement(texLeft, texTop, texRight, texBottom);
            elements.put(key, element);
            element.init();
        }
        drawElement(element, left, top, right-left, bottom-top);
    }
    public static void fillRectXZ(float left, float top, float right, float bottom, float y, int texture, float texLeft, float texTop, float texRight, float texBottom){
        if(right<left){
            float r = left;
            float l = right;
            right = r;
            left = l;
        }
        if(bottom<top){
            float b = top;
            float t = bottom;
            bottom = b;
            top = t;
        }
        bindTexture(texture);
        String key = "DizzyEngine:RectangleXZ_"+texLeft+"_"+texTop+"_"+texRight+"_"+texBottom;
        var element = elements.get(key);
        if(element==null){
            element = createXZRectangleElement(texLeft, texTop, texRight, texBottom);
            elements.put(key, element);
            element.init();
        }
        drawElement(element, left, y, top, right-left, y, bottom-top);
    }

    @Deprecated
    public static void fillPolygon(float[] xPoints, float[] yPoints){
        unbindTexture();
        int points = xPoints.length;
        if(points>4){
            float x0 = xPoints[0];
            float y0 = yPoints[0];
            for(int i = 1; i<xPoints.length-1; i++){
                fillPolygon(new float[]{x0, xPoints[i], xPoints[i+1]}, new float[]{y0, yPoints[i], yPoints[i+1]});
            }
            return;
        }
        if(points<3)throw new IllegalArgumentException("Invalid number of points for polygon: "+points);
        if(points==3){
            drawScreenTri(xPoints[0], yPoints[0], xPoints[1], yPoints[1], xPoints[2], yPoints[2], 1, 0, 0, 0, 0, 0, 0);
        }
        if(points==4){
            drawScreenQuad(xPoints[0], yPoints[0], xPoints[1], yPoints[1], xPoints[2], yPoints[2], xPoints[3], yPoints[3], 1, 0, 0, 0, 0, 0, 0, 0, 0);
        }
    }
    @Deprecated
    public static void fillTri(float x1, float y1, float x2, float y2, float x3, float y3){
        drawScreenTri(x1, y1, x2, y2, x3, y3, 1, 0, 0, 0, 0, 0, 0);
    }
    @Deprecated
    public static void fillQuad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4){
        drawScreenQuad(x1, y1, x2, y2, x3, y3, x4, y4, 1, 0, 0, 0, 0, 0, 0, 0, 0);
    }
    @Deprecated
    public static void drawScreenTri(float x1, float y1, float x2, float y2, float x3, float y3, float z, float s0, float t0, float s1, float t1, float s2, float t2){
        int vao = glGenVertexArrays();
        int vbo = glGenBuffers();
        int ebo = glGenBuffers();

        float[] verticies = new float[]{
            x1, y1, z, 0, 0, -1, s0, t0,
            x2, y2, z, 0, 0, -1, s1, t1,
            x3, y3, z, 0, 0, -1, s2, t2
        };
        int[] indicies = new int[]{
            0, 1, 2
        };

        glBindVertexArray(vao);

        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

        //pos
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

        //norm
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

        //tex
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

        glDrawElements(GL_TRIANGLES, 3, GL_UNSIGNED_INT, 0); //actually draw it
        glBindVertexArray(0);
        glDeleteBuffers(ebo);
        glDeleteBuffers(vbo);
        glDeleteVertexArrays(vao);
    }
    @Deprecated
    public static void drawScreenQuad(float x1, float y1, float x2, float y2, float x3, float y3, float x4, float y4, float z, float s0, float t0, float s1, float t1, float s2, float t2, float s3, float t3){
        drawQuad(new Vector3f(x1, y1, z), new Vector3f(x2, y2, z), new Vector3f(x3, y3, z), new Vector3f(x4, y4, z), new Vector2f(s0, t0), new Vector2f(s1, t1), new Vector2f(s2, t2), new Vector2f(s3, t3), new Vector3f(0, 0, -1));
    }

    @Deprecated
    public static void drawTri(Vector3f p1, Vector3f p2, Vector3f p3, Vector2f uv1, Vector2f uv2, Vector2f uv3, Vector3f n1, Vector3f n2, Vector3f n3){
        int vao = glGenVertexArrays();
        int vbo = glGenBuffers();
        int ebo = glGenBuffers();

        float[] verticies = new float[]{
            p1.x, p1.y, p1.z, n1.x, n1.y, n1.z, uv1.x, uv1.y,
            p2.x, p2.y, p2.z, n2.x, n2.y, n2.z, uv2.x, uv2.y,
            p3.x, p3.y, p3.z, n3.x, n3.y, n3.z, uv3.x, uv3.y,};
        int[] indicies = new int[]{
            0, 1, 2
        };

        glBindVertexArray(vao);

        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

        //pos
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

        //norm
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

        //tex
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

        glDrawElements(GL_TRIANGLES, 3, GL_UNSIGNED_INT, 0); //actually draw it
        glBindVertexArray(0);
        glDeleteBuffers(ebo);
        glDeleteBuffers(vbo);
        glDeleteVertexArrays(vao);
    }
    @Deprecated
    public static void drawQuad(Vector3f p1, Vector3f p2, Vector3f p3, Vector3f p4, Vector2f uv1, Vector2f uv2, Vector2f uv3, Vector2f uv4, Vector3f normal){
        int vao = glGenVertexArrays();
        int vbo = glGenBuffers();
        int ebo = glGenBuffers();

        float[] verticies = new float[]{
            p1.x, p1.y, p1.z, normal.x, normal.y, normal.z, uv1.x, uv1.y,//top left
            p2.x, p2.y, p2.z, normal.x, normal.y, normal.z, uv2.x, uv2.y,//bottom left
            p3.x, p3.y, p3.z, normal.x, normal.y, normal.z, uv3.x, uv3.y,//top right
            p4.x, p4.y, p4.z, normal.x, normal.y, normal.z, uv4.x, uv4.y//bottom right
        };
        int[] indicies = new int[]{
            1, 0, 2,
            3, 1, 2
        };

        glBindVertexArray(vao);

        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, verticies, GL_STREAM_DRAW);

        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ebo);
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, indicies, GL_STREAM_DRAW);

        //pos
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 8*4, 0);

        //norm
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 3, GL_FLOAT, false, 8*4, 3*4);

        //tex
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(2, 2, GL_FLOAT, false, 8*4, 6*4);

        glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0); //actually draw it
        glBindVertexArray(0);
        glDeleteBuffers(ebo);
        glDeleteBuffers(vbo);
        glDeleteVertexArrays(vao);
    }
    @Deprecated
    public static void drawCircle(float x, float y, float innerRadius, float outerRadius){
        int resolution = (int)(2*MathUtil.pi()*outerRadius);
        if(innerRadius==0){
            fillRegularPolygon(x, y, Math.max(3, resolution), outerRadius);
            return;
        }
        fillHollowRegularPolygon(x, y, Math.max(3, resolution), innerRadius, outerRadius);
    }

    public static void fillRegularPolygon(float x, float y, int sides, float radius){
        fillRegularPolygon(x, y, sides, radius, radius);
    }
    public static void fillRegularPolygon(float x, float y, int sides, float radiusX, float radiusY){
        if(sides<3)
            throw new IllegalArgumentException("A polygon must have at least 3 sides!");
        bindTexture(0);
        String key = "DizzyEngine:RegularPolygon_"+sides;
        var element = elements.get(key);
        if(element==null){
            element = createRegularPolygonElement(sides);
            elements.put(key, element);
            element.init();
        }
        drawElement(element, x, y, radiusX, radiusY);
    }
    public static void fillHollowRegularPolygon(float x, float y, int sides, float innerRadius, float outerRadius){
        fillHollowRegularPolygon(x, y, sides, innerRadius, innerRadius, outerRadius, outerRadius);
    }
    public static void fillHollowRegularPolygon(float x, float y, int sides, float innerRadiusX, float innerRadiusY, float outerRadiusX, float outerRadiusY){
        if(sides<3)
            throw new IllegalArgumentException("A polygon must have at least 3 sides!");
        float sizeRatioX = innerRadiusX/outerRadiusX;
        float sizeRatioY = innerRadiusY/outerRadiusY;
        bindTexture(0);
        String key = "DizzyEngine:HollowRegularPolygon_"+sides+"_"+sizeRatioX+"_"+sizeRatioY;
        var element = elements.get(key);
        if(element==null){
            element = createHollowRegularPolygonElement(sides, sizeRatioX, sizeRatioY);
            elements.put(key, element);
            element.init();
        }
        drawElement(element, x, y, outerRadiusX, outerRadiusY);
    }
    public static void fillHollowRegularPolygonSegment(float x, float y, int sides, float innerRadiusX, float innerRadiusY, float outerRadiusX, float outerRadiusY, int left, int right){
        if(sides<3)
            throw new IllegalArgumentException("A polygon must have at least 3 sides!");
        while(left<0)left += sides;
        while(right<0)right += sides;
        while(left>sides)left -= sides;
        while(right>sides)right -= sides;
        float sizeRatioX = innerRadiusX/outerRadiusX;
        float sizeRatioY = innerRadiusY/outerRadiusY;
        bindTexture(0);
        String key = "DizzyEngine:HollowRegularPolygonSegment_"+sides+"_"+sizeRatioX+"_"+sizeRatioY+"_"+left+"_"+right;
        var element = elements.get(key);
        if(element==null){
            element = createHollowRegularPolygonSegmentElement(sides, sizeRatioX, sizeRatioY, left, right);
            elements.put(key, element);
            element.init();
        }
        drawElement(element, x, y, outerRadiusX, outerRadiusY);
    }
    public static void fillHollowCosGear(float x, float y, float innerRadius, float outerRadius, float toothSize, int teeth, float rotation){
        fillHollowCosGear(x, y, innerRadius, outerRadius, toothSize, teeth, rotation, 10);
    }
    public static void fillHollowCosGear(float x, float y, float innerRadius, float outerRadius, float toothSize, int teeth, float rotation, int resolution){
        if(teeth<3)
            throw new IllegalArgumentException("A gear must have at least 3 teeth!");
        float sizeRatio = innerRadius/outerRadius;
        float toothSizeRatio = toothSize/outerRadius;
        bindTexture(0);
        String key = "DizzyEngine:HollowCosGear_"+teeth+"_"+resolution+"_"+toothSizeRatio+"_"+sizeRatio;
        var element = elements.get(key);
        if(element==null){
            element = createHollowCosGearElement(teeth, resolution, toothSizeRatio, sizeRatio);
            elements.put(key, element);
            element.init();
        }
        translate(x, y);
        modelMatStack.mul(new Matrix4f().rotate(rotation, 0, 0, 1));
        drawElement(element, 0, 0, outerRadius, outerRadius);
        unTranslate();
    }
    /**
     * Wraps text around \n and at a specified length
     *
     * @param text The full string of text to draw
     * @param width The maximum width for each line
     * @param height The text height, used to measure string width
     * @param drawFunc The function to draw each line of text (line number
     * starting at 0, and line text)
     */
    public static void wrapText(String text, float width, float height, BiConsumer<Integer, String> drawFunc){
        wrapText(text, (i) -> width, height, drawFunc);
    }
    /**
     * Wraps text around \n and at a specified length
     *
     * @param text The full string of text to draw
     * @param width The maximum width for each line (as a function of line #)
     * @param height The text height, used to measure string width
     * @param drawFunc The function to draw each line of text (line number
     * starting at 0, and line text)
     */
    public static void wrapText(String text, Function<Integer, Float> width, float height, BiConsumer<Integer, String> drawFunc){
        int lineNumber = 0;
        while(!text.isEmpty()){
            String line = text.charAt(0)+"";
            int i;
            for(i = 1; i<text.length(); i++){
                if(line.contains("\n"))break;//next line
                String newLine = line+text.charAt(i);
                if(getStringWidth(newLine, height)>width.apply(lineNumber))
                    break;
                line = newLine;
            }
            drawFunc.accept(lineNumber++, line);
            text = text.substring(i);
        }
    }
    /**
     * Wraps text around words separated by spaces, and around \n. Ignores
     * leading & trailing whitespace.
     *
     * @param text The full string of text to draw
     * @param width The maximum width for each line
     * @param height The text height, used to measure string width
     * @param drawFunc The function to draw each line of text (line number
     * starting at 0, and line text)
     */
    public static void wordWrapText(String text, float width, float height, BiConsumer<Integer, String> drawFunc){
        wordWrapText(text, (i) -> width, height, drawFunc);
    }
    /**
     * Wraps text around words separated by spaces, and around \n. Ignores
     * leading & trailing whitespace.
     *
     * @param text The full string of text to draw
     * @param width The maximum width for each line (as a function of line #)
     * @param height The text height, used to measure string width
     * @param drawFunc The function to draw each line of text (line number
     * starting at 0, and line text)
     */
    public static void wordWrapText(String text, Function<Integer, Float> width, float height, BiConsumer<Integer, String> drawFunc){
        ArrayList<String> words = new ArrayList<>(Arrays.asList(text.replace("\n", "\n ").split(" ")));
        int lineNumber = 0;
        while(!words.isEmpty()){
            String line = words.remove(0);

            while(!words.isEmpty()){
                if(line.contains("\n"))break;//next line
                String newLine = line+" "+words.get(0);
                if(getStringWidth(newLine, height)>width.apply(lineNumber))
                    break;
                words.remove(0);
                line = newLine;
            }
            drawFunc.accept(lineNumber++, line.trim());
        }
    }
    public static void drawText(float x, float y, String text, float height){
        if(height<0)return;
        var font = getFont();
        bindTexture(font.texture);
        for(int i = 0; i<text.length(); i++){
            char c = text.charAt(i);
            if(c=='\n'){
                if(i==text.length()-1)continue;//last character of string, ignore
                throw new IllegalArgumentException("Cannot draw newline character!");
            }
            FontCharacter character = font.getCharacter(c);
            if(character==null){
                System.err.println("Unknown font character: "+c);
                character = font.getCharacter('?');
            }
            model(createModelMatrix(x, y+height, height, height));
            character.draw();
            x += character.dx/font.height*height;
            y += character.dy/font.height*height;
        }
        resetModelMatrix();
    }
    public static void drawCenteredText(float left, float top, float right, float bottom, String text){
        float width = getStringWidth(text, bottom-top);
        while(width>right-left&&!text.isEmpty()){
            text = text.substring(0, text.length()-1);
            width = getStringWidth(text, bottom-top);
        }
        drawText((left+right)/2-width/2, top, text, bottom-top);
    }
    public static void drawRightText(float left, float top, float right, float bottom, String text){
        float width = getStringWidth(text, bottom-top);
        while(width>right-left&&!text.isEmpty()){
            text = text.substring(0, text.length()-1);
            width = getStringWidth(text, bottom-top);
        }
        drawText((left+right)/2-width, top, text, bottom-top);
    }
    public static void drawText(float left, float top, float right, float bottom, String text){
        float width = getStringWidth(text, bottom-top);
        while(width>right-left&&!text.isEmpty()){
            text = text.substring(0, text.length()-1);
            width = getStringWidth(text, bottom-top);
        }
        drawText(left, top, text, bottom-top);
    }
    public static float getStringWidth(String text, float height){
        return getFont().getStringWidth(text, height);
    }
    public static void setColor(Color c){
        setColor(c.getRed()/255f, c.getGreen()/255f, c.getBlue()/255f, c.getAlpha()/255f);
    }
    public static void setColor(Color c, float alpha){
        setColor(c.getRed()/255f, c.getGreen()/255f, c.getBlue()/255f, c.getAlpha()/255f*alpha);
    }
    private static Vector4f currentColor = new Vector4f(1, 1, 1, 1);
    public static void setColor(float red, float green, float blue, float alpha){
        if(currentColor.equals(red, green, blue, alpha))return;
        shader.setUniform4f("color", red, green, blue, alpha);
        currentColor.set(red, green, blue, alpha);
    }
    /** Replace the default after context loss, abandoning its old GL names. */
    public static void restoreDefaultShader(Shader shader){
        if(defaultShader!=null && defaultShader!=shader)defaultShader.abandonContext();
        setDefaultShader(shader);
    }
    public static void setDefaultShader(Shader shader){
        defaultShader = shader;
        // A newly linked program has default uniforms, irrespective of cached state.
        currentColor.set(Float.NaN, Float.NaN, Float.NaN, Float.NaN);
        boundTexture = -1;
    }
    public static void resetShader(){
        setShader(defaultShader);
    }
    public static void setShader(Shader shader){
        Renderer.shader = shader;
        shader.use();
    }
    public static void resetShaderInstanced(){
        setShaderInstanced(defaultShader);
    }
    public static void setShaderInstanced(Shader shader){
        Renderer.shader = shader.instanced;
        shader.useInstanced();
    }
    private static Matrix4f createModelMatrix(float x, float y, float scaleX, float scaleY){
        return new Matrix4f().setTranslation(x, y, 0).scaleXY(scaleX, scaleY);
    }
    public static void model(Matrix4f matrix){
        setExactModelMatrix(modelMatStack.mul(matrix, matrix));
    }
    public static void pushModel(Matrix4f matrix){
        modelMatStack.pushMatrix();
        modelMatStack.mul(matrix);
        resetModelMatrix();
    }
    public static void popModel(){
        modelMatStack.popMatrix();
        resetModelMatrix();
    }
    public static void setModel(Matrix4f matrix){
        resetModelMatrix();
        model(matrix);
    }
    private static void setExactModelMatrix(Matrix4f matrix){
        shader.setUniformMatrix4fv("model", matrix);
    }
    public static void resetModelMatrix(){
        model(new Matrix4f());
    }
    private static Matrix4f lastView = new Matrix4f();
    public static Matrix4f getViewMatrix(){ return new Matrix4f(lastView); }
    public static Matrix4f getProjectionMatrix(){ return new Matrix4f(lastProjection); }
    public static void view(Matrix4f matrix){
        setExactView(applyViewMatrixPreProcessors(new Matrix4f(matrix)));
    }
    public static Matrix4f applyViewMatrixPreProcessors(Matrix4f matrix){
        for(var preprocessor : viewPreprocessors){
            matrix = preprocessor.apply(matrix);
        }
        return matrix;
    }
    public static void setExactView(Matrix4f matrix){
        lastView.set(matrix);
        shader.setUniformMatrix4fv("view", matrix);
    }
    public static void setTemporaryView(Matrix4f matrix){
        shader.setUniformMatrix4fv("view", matrix);
    }
    public static void restoreView(){
        setExactView(lastView);
    }
    private static Matrix4f lastProjection = new Matrix4f();
    public static void projection(Matrix4f matrix){
        lastProjection.set(matrix);
        shader.setUniformMatrix4fv("projection", matrix);
    }
    public static void setTemporaryProjection(Matrix4f matrix){
        shader.setUniformMatrix4fv("projection", matrix);
    }
    public static void restoreProjection(){
        projection(lastProjection);
    }
    private static int boundTexture = -1;
    public static void unbindTexture(){
        bindTexture(0);
    }
    public static void bindTexture(int tex){
        glBindTexture(GL_TEXTURE_2D, tex);
        if(boundTexture==tex)return;
        if(tex==0)shader.setUniform4f("noTex", 1f, 1f, 1f, 0f);
        else
            shader.setUniform4f("noTex", 0f, 0f, 0f, 0f);
        boundTexture = tex;
    }
    public static void bound(float left, float top, float right, float bottom){
        if(boundStack.size()>=1024)
            throw new StackOverflowError("Exceeded render  bound stack limit! ("+boundStack.size()+")");
        boundStack.push(new Bound(modelMatStack.get(new Matrix4f()), left, top, right, bottom));
        redrawStencil();
    }
    public static void translate(float x, float y){
        translate(x, y, 1, 1);
    }
    public static void translate(float x, float y, float sx, float sy){
        modelMatStack.pushMatrix();
//        createModelMatrix(x, y, sx, sy).mul(modelMatStack, modelMatStack);
        modelMatStack.mul(createModelMatrix(x, y, sx, sy));
        resetModelMatrix();
    }
    public static void redrawStencil(){
        glStencilOp(GL_KEEP, GL_KEEP, GL_REPLACE);
        glStencilFunc(GL_ALWAYS, 1, 0xff);
        glStencilMask(0xff);
        glClearColor(0f, 0f, 0f, 0f);
        glClear(GL_STENCIL_BUFFER_BIT);
        glColorMask(false, false, false, false);
        glDepthMask(false);
        for(int i = 0; i<boundStack.size(); i++){
            Bound bound = boundStack.get(i);
            setExactModelMatrix(bound.modelMatrix);
            bound.draw();
        }
        glStencilFunc(GL_NOTEQUAL, 1, 0xff);
        glDepthMask(true);
        glColorMask(true, true, true, true);
        glStencilMask(0x00);
        resetModelMatrix();
    }
    public static void unTranslate(){
        modelMatStack.popMatrix();
        resetModelMatrix();
    }
    public static void unBound(){
        boundStack.pop();
        redrawStencil();
    }
    public static void clearTranslationsAndBounds(){
        clearTranslations();
        clearBounds();
    }
    public static void clearTranslations(){
        modelMatStack.clear();
        resetModelMatrix();
    }
    public static void clearBounds(){
        if(!boundStack.isEmpty())
            Logger.warn("Found "+boundStack.size()+" bounds after frame render! Clearing stencil...");
        boundStack.clear();
        redrawStencil();
    }
    public static float getPreferredTextHeight(){
        return DizzyEngine.getUIContext().getUnitScale()*preferredTextScale;
    }
    private static class Bound{
        private final Matrix4f modelMatrix;
        private final float left;
        private final float top;
        private final float right;
        private final float bottom;
        public Bound(Matrix4f modelMatrix, float left, float top, float right, float bottom){
            this.modelMatrix = modelMatrix;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
        public void draw(){
            var size = DizzyEngine.screenSize;
            fillRect(-size.x, -size.y, left, size.y);
            fillRect(left, -size.y, right, top);
            fillRect(left, bottom, right, size.y);
            fillRect(right, -size.y, size.x, size.y);
        }
    }
    public static void drawElement(String name, float x, float y, float scaleX, float scaleY){
        drawElement(name, x, y, 1, scaleX, scaleY, 1);
    }
    public static void drawElement(String name, float x, float y, float z, float scaleX, float scaleY, float scaleZ){
        model(new Matrix4f().setTranslation(x, y, z).scale(scaleX, scaleY, scaleZ));
        drawElement(name);
        resetModelMatrix();
    }
    public static void drawElement(String name){
        if(!elements.containsKey(name))
            throw new IllegalArgumentException("Cannot draw element: "+name+" does not exist!");
        elements.get(name).draw();
    }
    public static void drawElement(Element element, float x, float y, float width, float height){
        drawElement(element, x, y, 1, width, height, 1);
    }
    public static void drawElement(Element element, float x, float y, float z, float width, float height, float depth){
        model(new Matrix4f().setTranslation(x, y, z).scale(width, height, depth));
        drawElement(element);
        resetModelMatrix();
    }
    public static void drawElement(Element element){
        element.draw();
    }
    public static void reset(){
        resetShader();
        clearTranslationsAndBounds();
        unbindTexture();
        setColor(1f, 1f, 1f, 1f);
    }
    public static interface Element{
        public void init();
        public void draw();
        public void cleanup();
    }
}
